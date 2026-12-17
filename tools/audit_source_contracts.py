#!/usr/bin/env python3
"""Bounded, read-only source contracts. Fetch metadata, never video/image bodies.

Routes and headers come from the shipped configuration. Each failed contract is
reported separately; this tool never publishes config or disables a provider.
"""
import argparse
import html
from html.parser import HTMLParser
import json
import pathlib
import re
import sys
import urllib.parse as url
import urllib.request
import urllib.error
from datetime import datetime, timezone

from refresh_onlyfap_creator_index import FapelloCreatorParser, fapello_model_slug

ROOT = pathlib.Path(__file__).resolve().parents[1]
CONFIG = json.loads((ROOT / 'app/src/main/assets/source_config_defaults.json').read_text())['sources']
MAX_RESPONSE = 2 * 1024 * 1024
RESULTS = []
CACHE = {}
HTTP_EVIDENCE = []


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def fetch(address, source='', ajax=False, head=False, headers_override=None):
    key = (address, source, ajax, head, tuple(sorted((headers_override or {}).items())))
    if key in CACHE:
        return CACHE[key]
    config = CONFIG.get(source, {})
    headers = {'User-Agent': config.get('userAgent', 'Mozilla/5.0'), **config.get('requestHeaders', {})}
    if ajax:
        headers.update(config.get('ajaxHeaders', {}))
    headers['Accept-Encoding'] = 'identity'
    headers['Referer'] = config.get('refererOverride') or config.get('baseUrl') or config.get('indexUrl') or address
    headers.update(headers_override or {})
    request = urllib.request.Request(address, headers=headers, method='HEAD' if head else 'GET')
    try:
        response = urllib.request.urlopen(request, timeout=12)
    except urllib.error.HTTPError as error:
        HTTP_EVIDENCE.append({'url': address, 'status': error.code,
                              'content_type': error.headers.get('Content-Type', '')})
        raise
    with response:
        evidence = {'url': address, 'final_url': response.url, 'status': response.status,
                    'content_type': response.headers.get('Content-Type', '')}
        HTTP_EVIDENCE.append(evidence)
        require(response.status == 200, f'HTTP {response.status}')
        if head:
            result = response.headers.get('Content-Type', '')
        else:
            payload = response.read(MAX_RESPONSE + 1)
            require(len(payload) <= MAX_RESPONSE, 'metadata exceeded 2 MB cap')
            result = payload.decode('utf8', errors='replace')
            title = re.search(r'<title[^>]*>(.*?)</title>', result, re.I | re.S)
            if title: evidence['title'] = html.unescape(title.group(1)).strip()[:160]
            lower = result.lower()
            require(not any(marker in lower for marker in ('site unavailable', 'cf-chl-', 'checking your browser', 'verify you are human', 'just a moment...', 'checkpoint | sentinel')), 'upstream unavailable/challenge response')
    CACHE[key] = result
    return result


class Metadata(HTMLParser):
    def __init__(self, body, base):
        super().__init__(convert_charrefs=True)
        self.base, self.links, self.images, self.frames, self.media = base, [], [], [], []
        self.feed(body)

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        for attr, output in [('href', self.links if tag == 'a' else []),
                             ('src', self.images if tag == 'img' else self.frames if tag == 'iframe' else self.media if tag in ('video', 'source') else [])]:
            value = attrs.get(attr) or (attrs.get('data-src') if attr == 'src' else '')
            if value:
                output.append(url.urljoin(self.base, value))
        if tag == 'meta':
            key = attrs.get('property') or attrs.get('name', '')
            if key.startswith('og:video') or key == 'twitter:player:stream':
                self.media.append(url.urljoin(self.base, attrs.get('content', '')))
            elif key == 'og:image' and attrs.get('content'):
                self.images.append(url.urljoin(self.base, attrs['content']))


def route(source, key, **values):
    path = CONFIG[source]['routes'][key]
    for token, value in values.items():
        path = path.replace('{' + token + '}', url.quote(str(value), safe=''))
    require('{' not in path and '}' not in path, 'unfilled configured route token')
    return url.urljoin(CONFIG[source]['baseUrl'], path)


def https(value):
    parsed = url.urlsplit(str(value))
    return parsed.scheme == 'https' and bool(parsed.hostname) and not parsed.username and not parsed.password


def canonical_links(body, base, pattern):
    host = url.urlsplit(base).hostname.removeprefix('www.')
    return set(address.split('#')[0] for address in Metadata(body, base).links
               if url.urlsplit(address).hostname and url.urlsplit(address).hostname.removeprefix('www.') == host
               and re.fullmatch(pattern, url.urlsplit(address).path))


def pages(source, first, second, parse):
    left, right = parse(fetch(first, source), first), parse(fetch(second, source), second)
    require(bool(left), 'first page has no canonical results')
    require(bool(right), 'second page has no canonical results')
    require(bool(set(right) - set(left)), 'pagination repeated first-page results')
    return left


def artwork(body, base, source):
    images = [address for address in Metadata(body, base).images if https(address) and not address.endswith('.svg')]
    require(bool(images), 'usable artwork URL missing')
    require(fetch(images[0], source, head=True).lower().startswith('image/'), 'artwork HEAD did not return an image')


def detail(body, base):
    media = Metadata(body, base).media
    media.extend(html.unescape(match).replace('\\/', '/') for match in re.findall(r'https?://[^\s\"\'<>]+?\.(?:mp4|m3u8|mpd|webm|m4v)(?:\?[^\s\"\'<>]*)?', body.replace('\\/', '/'), re.I))
    require(any(https(address) for address in media), 'direct playable metadata missing')


def rows(body):
    data = json.loads(body)
    if isinstance(data, list):
        return data
    if isinstance(data, dict):
        for key in ('creators', 'items', 'results', 'data', 'posts'):
            if isinstance(data.get(key), list):
                return data[key]
    raise ValueError('creator JSON list envelope missing')


def creator(row):
    require(isinstance(row, dict), 'creator row is not an object')
    service, identifier = str(row.get('service', '')), str(row.get('id') or row.get('creatorId') or row.get('creator_id') or row.get('user') or '')
    require(bool(re.fullmatch(r'[a-zA-Z0-9_-]+', service)) and bool(re.fullmatch(r'[a-zA-Z0-9_-]+', identifier)), 'invalid creator service/id')
    address = CONFIG['onlyhaven']['baseUrl'] + f'creators/{service}/{identifier}'
    require(https(address), 'canonical creator profile URL invalid')
    for key in ('avatarUrl', 'avatar_url', 'imageUrl', 'image_url'):
        if row.get(key):
            require(https(row[key]), f'unusable {key}')
    avatar = row.get('avatar')
    if isinstance(avatar, str) and avatar.startswith('http'):
        require(https(avatar), 'unusable avatar URL')
    return address


def run(source, contract, callback):
    try:
        callback()
        result = {'source': source, 'contract': contract, 'status': 'PASS'}
    except Exception as error:
        result = {'source': source, 'contract': contract, 'status': 'FAIL', 'reason': f'{type(error).__name__}: {error}'}
    RESULTS.append(result)
    print(json.dumps(result), flush=True)


def onlyhaven():
    name, source = 'onlyhaven', CONFIG['onlyhaven']
    matches = {}
    for query in ('nolantwink', 'Nolan'):
        def search(query=query):
            found = rows(fetch(route(name, 'creatorSearchApi', query=query, limit=20, offset=0), name, ajax=True))
            require(bool(found), f'{query}: creator search returned no creators')
            wanted = re.sub('[^a-z0-9]', '', query.lower())
            confirmed = [row for row in found if any(wanted in re.sub('[^a-z0-9]', '', str(row.get(key, '')).lower())
                         for key in ('name', 'displayName', 'display_name', 'username', 'id'))]
            require(bool(confirmed), f'{query}: API did not return a matching creator')
            for row in confirmed:
                creator(row)
            matches[query] = confirmed
        run(name, f'creator-search/{query}/canonical-metadata', search)
    def html_search():
        address = route(name, 'creatorSearch', query='Nolan')
        body = fetch(address, name)
        links = canonical_links(body, address, r'/creators/[a-zA-Z0-9_-]+/[a-zA-Z0-9_-]+/?')
        # An app shell may contain no server-rendered creators. It must expose
        # actual JS assets and the independently tested API, not arbitrary text.
        require(bool(links) or bool(re.search(r'<script[^>]+src=[\"\'][^\"\']+\.js', body)), 'HTML search has neither creator links nor frontend JS contract')
    run(name, 'html-cq-search', html_search)
    for category, token in source['categoryValues'].items():
        if category == 'non_binary':
            continue
        def category_list(token=token):
            found = rows(fetch(route(name, 'creatorCategoryApi', category=token, limit=5, offset=0), name, ajax=True))
            require(bool(found), 'category has no creator metadata; needs review, never disables source')
            for row in found:
                creator(row)
                if row.get('gender'):
                    require(row['gender'] == token, 'provider returned a different gender')
        run(name, f'category/{category}', category_list)
    def male_search():
        found = rows(fetch(route(name, 'creatorCategorySearchApi', query='nolantwink', category=source['categoryValues']['men'], limit=20, offset=0), name, ajax=True))
        require(bool(found), 'nolantwink Men search returned no matching creators')
        broad = {creator(row) for row in matches.get('nolantwink', [])}
        identities = {creator(row) for row in found}
        require(bool(broad & identities), 'Men search did not return the canonical broad-search creator')
        for row in found:
            if row.get('gender'):
                require(row['gender'] == source['categoryValues']['men'], 'Men search returned non-male metadata')
    run(name, 'nolantwink/men-membership', male_search)
    def profile_posts():
        require(bool(matches), 'creator search unavailable; cannot inspect profile')
        row = next(iter(matches.values()))[0]
        address = creator(row)
        body = fetch(address, name)
        require(bool(Metadata(body, address).images) or bool(re.search(r'<script[^>]+src=', body)), 'profile metadata/frontend missing')
        found = rows(fetch(route(name, 'creatorPostsApi', service=row['service'], id=row['id'], page=1, limit=2, offset=0), name, ajax=True))
        require(bool(found), 'profile posts API returned no posts')
        media = json.dumps(found)
        require(bool(re.search(r'"(?:path|url|name|file|attachments|files|media)"', media)), 'posts lack media metadata')
        image = source['imageBaseUrl'] + f"creator/{row['service']}/{row['id']}/avatar.webp"
        require(fetch(image, name, head=True).lower().startswith('image/'), 'canonical avatar HEAD is not an image')
    run(name, 'profile/posts/avatar', profile_posts)


def fapello():
    source, base = 'fapello', CONFIG['fapello']['baseUrl']
    def parse(body, address):
        parser = FapelloCreatorParser(base)
        parser.feed(body)
        return {url.urljoin(base, slug + '/') for _, slug in parser.creators}
    discovered, posts = set(), set()
    def discover():
        discovered.update(pages(source, route(source, 'listingNewFirst', page=1), route(source, 'listingNewPage', page=2), parse))
    run(source, 'discover/pagination', discover)
    def search():
        addresses = []
        for offset in (0, 5):
            body = fetch(route(source, 'search', query='anna', limit=5, offset=offset), source, ajax=True)
            candidates = set()
            try:
                data = json.loads(body)
                def collect(value):
                    if isinstance(value, list):
                        for entry in value: collect(entry)
                    elif isinstance(value, dict):
                        address = next((value.get(key) for key in ('url', 'profile_url', 'profileUrl', 'href') if value.get(key)), '')
                        slug = fapello_model_slug(address, base) if address else ''
                        if slug and any(value.get(key) for key in ('name', 'title', 'username', 'model')):
                            candidates.add(url.urljoin(base, slug + '/'))
                        for key in ('results', 'models', 'items', 'data', 'suggestions'): collect(value.get(key))
                    elif isinstance(value, str) and '<' in value: candidates.update(parse(value, base))
                collect(data)
            except json.JSONDecodeError:
                candidates = parse(body, base)
            require(bool(candidates), f'search offset {offset}: no canonical creators')
            addresses.append(candidates)
        require(bool(addresses[1] - addresses[0]), 'search pagination repeated first batch')
        discovered.update(addresses[0])
    run(source, 'search/pagination', search)
    def profile():
        require(bool(discovered), 'no confirmed creator available')
        address = sorted(discovered)[0]
        body = fetch(address, source)
        artwork(body, address, source)
        slug = fapello_model_slug(address, base)
        gallery = fetch(route(source, 'creatorMedia', slug=slug, page=1), source, ajax=True)
        posts.update(link for link in Metadata(gallery, address).links if re.fullmatch(CONFIG[source]['patterns']['postPath'], url.urlsplit(link).path))
        require(bool(posts) or bool(Metadata(gallery, address).media), 'creator gallery has no post/media links')
    run(source, 'creator/profile/artwork/gallery', profile)
    def post():
        require(bool(posts), 'gallery offered no detail post to inspect')
        address = sorted(posts)[0]
        body = fetch(address, source)
        metadata = Metadata(body, address)
        require(bool(metadata.media) or bool(re.search(r'(?:contentUrl|og:image|uk-align-center)', body)), 'post has no original image/video metadata')
    run(source, 'post/original-media-metadata', post)


def inactive(source, contract, reason):
    result = {'source': source, 'contract': contract, 'status': 'INACTIVE', 'reason': reason}
    RESULTS.append(result)
    print(json.dumps(result), flush=True)


def bunkr(probe_balbums=False):
    source, base = 'bunkr', CONFIG['bunkr']['indexUrl']
    albums, media_links = set(), set()
    parse = lambda body, address: {link for link in Metadata(body, address).links if re.search(r'/a/[a-zA-Z0-9_-]+', url.urlsplit(link).path)}
    def index_search():
        batches, hit_batches = [], []
        for page in (1, 2):
            data = json.loads(fetch(f'https://bunkrsearch.link/api/search?q=anna&page={page}', source,
                                    headers_override={'Accept': 'application/json'}))
            require(data.get('page') == page and isinstance(data.get('results'), list),
                    'Bunkr Index page/results envelope invalid')
            grouped = {f'https://bunkr.cr/a/{row["album_slug"]}' for row in data['results'][:100]
                       if isinstance(row, dict) and re.fullmatch(r'[A-Za-z0-9_-]{2,128}',
                                                                str(row.get('album_slug', '')))}
            require(bool(grouped), 'Bunkr Index returned no canonical albums')
            batches.append(grouped)
            hit_batches.append({json.dumps(row, sort_keys=True) for row in data['results']})
        # File pages can share albums. New file hits must still advance.
        require(bool(hit_batches[1] - hit_batches[0]), 'Bunkr Index repeated first-page file hits')
        albums.update(batches[0])
    run(source, 'bunkr-index/active-search/pages-1-2', index_search)
    def listing():
        albums.update(pages(source, base, base + '?page=2', parse))
    if probe_balbums:
        run(source, 'balbums/discover/pagination', listing)
    else:
        inactive(source, 'balbums/discover/pagination',
                 'Native Balbums discovery disabled; manual browser access retained')
    def album():
        require(bool(albums), 'no canonical album to inspect')
        address = sorted(albums)[0]
        body = fetch(address, source)
        require(bool(Metadata(body, address).images), 'album thumbnails missing')
        media_links.update(link for link in Metadata(body, address).links if re.search(r'/(?:v|i|f)/[a-zA-Z0-9_-]+', url.urlsplit(link).path))
        require(bool(media_links), 'album media-detail links missing')
    run(source, 'album/thumbnails/media-links', album)
    def search():
        found = parse(fetch(base + '?search=anna&mode=broad&page=1', source), base)
        require(bool(found), 'album search returned no album links')
    if probe_balbums:
        run(source, 'balbums/search', search)
    else:
        inactive(source, 'balbums/search',
                 'Native Balbums fallback disabled after repeated verification HTTP 403')
    def playable():
        require(bool(media_links), 'album has no media detail to inspect')
        address = sorted(media_links, key=lambda link: ('/v/' not in link, link))[0]
        body = fetch(address, source)
        cdn = re.search(r'\bjsCDN\s*=\s*["\']([^"\']+)', body, re.I)
        if cdn:
            asset = cdn.group(1).replace('\\/', '/')
            require(https(asset), 'signed CDN metadata has no HTTPS media URL')
            signer = CONFIG[source]['signUrl'] + '?path=' + url.quote(url.urlsplit(asset).path, safe='')
            origin = url.urlsplit(address)
            signed = json.loads(fetch(signer, source, ajax=True, headers_override={
                'Origin': origin.scheme + '://' + origin.netloc, 'Referer': address}))
            require(bool(signed.get('token')) and bool(signed.get('ex')), 'signed resolver response lacks token/expiry')
        elif '/i/' in address:
            require(bool(Metadata(body, address).images), 'image detail lacks original artwork metadata')
        else:
            detail(body, address)
    run(source, 'media-detail/signed-or-direct-resolution', playable)


def wiki(source):
    base = CONFIG[source]['baseUrl']
    profiles = set()
    def search():
        address = url.urljoin(base, CONFIG[source]['searchRoute'].replace('{query}', 'Anna'))
        body = fetch(address, source)
        profiles.update(address for address in canonical_links(body, base, r'/(?!search|photos|videos)[^/?#]+/?')
                        if 'anna' in url.unquote(url.urlsplit(address).path).lower())
        # WikiFeet also returns its search table in a JS array.
        for candidate in re.findall(r'"(?:url|href|path|slug|fetchname)"\s*:\s*"([^\"]+)"', body):
            canonical = url.urljoin(base, candidate if candidate.startswith('/') else '/' + candidate)
            if re.fullmatch(r'/[^/?#]+', url.urlsplit(canonical).path) and 'anna' in url.unquote(url.urlsplit(canonical).path).lower(): profiles.add(canonical)
        require(bool(profiles), 'search returned no canonical profile metadata')
    run(source, 'search/profile-lookup', search)
    def profile():
        require(bool(profiles), 'search unavailable; no profile to inspect')
        for address in sorted(profiles)[:3]:
            body = fetch(address, source)
            if re.search(r'\bcid\b|["\']cid["\']', body) and 'gallery' in body and 'cname' in body:
                picture = re.search(r'["\']?pid["\']?\s*:\s*([1-9]\d*)', body)
                require(bool(picture), 'profile gallery picture ids missing')
                # WikiFeet renders gallery <img> nodes in JavaScript. The app
                # derives the thumbnail URL from the provider's gallery pid.
                thumbnail = 'https://' + CONFIG[source]['thumbnailHost'] + '/' + picture.group(1) + '.jpg'
                require(fetch(thumbnail, source, head=True).lower().startswith('image/'), 'gallery thumbnail HEAD did not return an image')
                return
        raise ValueError('searched profiles lack cid/cname/gallery metadata')
    run(source, 'profile/gallery/artwork', profile)


def video_source(source):
    base = CONFIG.get(source, {}).get('baseUrl') or f'https://{source}.com/'
    if source == 'kaotic':
        first, second = route(source, 'feedFirst'), route(source, 'feedPage', page=2)
        pattern = r'/video/[^/?#]+'
    elif source == 'crazyshit':
        first, second, pattern = base, base + '2/', r'/(?:cnt/medias/\d+[^?#]*|video/[^/?#]+)'
    else:
        # EFukt's native repository exposes one latest page; use the site's
        # advertised pagination link if present, rather than inventing a route.
        first, second, pattern = base, None, r'/(?:[^/?#]+/)*\d+_[^/?#]+\.html'
    found = set()
    def listing():
        body = fetch(first, source)
        found.update(canonical_links(body, base, pattern))
        require(bool(found), 'listing lacks canonical video links')
        if second:
            pages(source, first, second, lambda text, address: canonical_links(text, base, pattern))
        else:
            links = Metadata(body, first).links
            next_page = next((address for address in links if url.urlsplit(address).hostname == url.urlsplit(base).hostname and re.search(r'(?:[?&]page=2|/page/2|/2/)', address)), None)
            if next_page:
                pages(source, first, next_page, lambda text, address: canonical_links(text, base, pattern))
    run(source, 'listing/pagination', listing)
    def playable():
        require(bool(found), 'no listing video to inspect')
        address = sorted(found)[0]
        body = fetch(address, source)
        detail(body, address)
        artwork(body, address, source)
    run(source, 'detail/playable-metadata/artwork', playable)
    def search():
        address = base + ('search/car/' if source == 'crazyshit' else 'search/funny/')
        require(bool(canonical_links(fetch(address, source), base, pattern)), 'search returned no canonical video links')
    if source in ('crazyshit', 'efukt'):
        run(source, 'search', search)
    if source == 'crazyshit':
        def categories():
            address = base + 'categories/'
            found = canonical_links(fetch(address, source), base, r'/category/[^/?#]+/')
            require(bool(found), 'category directory returned no canonical categories')
            category = sorted(found)[0]
            require(bool(canonical_links(fetch(category, source), base, pattern)), 'category has no canonical content')
        run(source, 'categories/category-listing', categories)
    elif source == 'efukt':
        def series():
            address = base + 'series/'
            body = fetch(address, source)
            # Series links are provider catalog pages and may use a numeric id
            # or a descriptive slug. Require a series link or direct episodes.
            require(bool(canonical_links(body, base, r'/series/[^/?#]+/?')) or bool(canonical_links(body, base, pattern)), 'series catalog has neither series nor episode links')
        run(source, 'series/catalog', series)



class BaddiePlayer(HTMLParser):
    """Mirror the native player's inline document path without executing or fetching it."""
    def __init__(self, base, inline=False):
        super().__init__()
        self.base, self.inline = base, inline
        self.player_depth = self.video_depth = self.documents = 0
        self.playable = False

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if tag == 'div' and (self.player_depth or 'responsive-player' in (attrs.get('class') or '').split()):
            self.player_depth += 1
        if tag == 'iframe' and self.player_depth and not self.inline:
            doc = attrs.get('srcdoc') or ''
            if 0 < len(doc) <= 256 * 1024:
                self.documents += 1
                nested = BaddiePlayer(self.base, inline=True)
                nested.feed(doc)
                nested.close()
                self.playable |= nested.playable
        if tag == 'video':
            self.video_depth += 1
        if tag not in ('video', 'source') or not self.video_depth or not attrs.get('src'):
            return
        try:
            address = url.urljoin(self.base, attrs['src'].strip())
            asset = url.urlsplit(address)
            host = url.urlsplit(self.base).hostname.removeprefix('www.')
            if self.inline and (asset.hostname not in (host, 'cdn.' + host)
                                or asset.username is not None or asset.port is not None):
                return
            if https(address) and asset.path.lower().endswith(('.mp4', '.m4v', '.webm')):
                self.playable = True
        except ValueError:
            return

    def handle_endtag(self, tag):
        if tag == 'div' and self.player_depth:
            self.player_depth -= 1
        if tag == 'video' and self.video_depth:
            self.video_depth -= 1


def baddie_player(body, address):
    player = BaddiePlayer(address)
    player.feed(body)
    player.close()
    if player.playable:
        return
    # Retain the legacy player. Do not count media strings in scripts or ad frames.
    frames = [frame for frame in Metadata(body, address).frames if 'player-x.php' in frame and 'q=' in frame]
    require(bool(frames), f'no playable video or legacy player ({player.documents} inline documents, '
            f'{len(Metadata(body, address).frames)} linked frames, {len(body)} page characters)')
    detail(fetch(frames[0], 'baddiehub'), frames[0])


class BaddieCards(HTMLParser):
    """Sample thumbnail links in feed order, excluding navigation and category links."""
    def __init__(self, body, base):
        super().__init__()
        self.base, self.anchor, self.cards = base, '', {}
        self.feed(body)
        self.close()

    def handle_starttag(self, tag, attrs):
        if tag == 'a':
            self.anchor = (dict(attrs).get('href') or '').strip()
        elif tag == 'img' and self.anchor:
            link = url.urlsplit(url.urljoin(self.base, self.anchor))
            canonical = link._replace(query='', fragment='').geturl()
            slug = link.path.strip('/').lower()
            excluded = {'categories', 'category', 'tags', 'tag', 'login', 'register', 'privacy-policy', 'dmca', 'contact'}
            if (https(canonical) and link.hostname.removeprefix('www.') == url.urlsplit(self.base).hostname.removeprefix('www.')
                    and slug and '/' not in slug and slug not in excluded and not slug.startswith('wp-')):
                self.cards[canonical] = None

    def handle_endtag(self, tag):
        if tag == 'a':
            self.anchor = ''


def baddiehub():
    source, base = 'baddiehub', CONFIG['baddiehub']['baseUrl']
    def parse(body, address):
        return list(BaddieCards(body, address).cards)
    found, categories = [], set()
    def listing():
        found.extend(pages(source, route(source, 'listingFirst'), route(source, 'listingPage', page=2), parse))
    run(source, 'listing/pagination', listing)
    def directory():
        categories.update(pages(source, route(source, 'categoriesFirst'), route(source, 'categoriesPage', page=2), lambda body, address: canonical_links(body, base, r'/category/[^/?#]+/')))
    run(source, 'categories/pagination', directory)
    def category():
        require(bool(categories), 'no category to inspect')
        slug = url.urlsplit(sorted(categories)[0]).path.strip('/').split('/')[-1]
        pages(source, route(source, 'categoryFirst', slug=slug, page=1), route(source, 'categoryPage', slug=slug, page=2), parse)
    run(source, 'category/listing/pagination', category)
    def playable():
        require(bool(found), 'no listing video to inspect')
        address = found[0]
        body = fetch(address, source)
        baddie_player(body, address)
        artwork(body, address, source)
    run(source, 'detail/player/playable-metadata/artwork', playable)


def main():
    checks = {'onlyhaven': onlyhaven, 'fapello': fapello, 'bunkr': bunkr,
              'wikifeetx': lambda: wiki('wikifeetx'),
              'kaotic': lambda: video_source('kaotic'), 'baddiehub': baddiehub,
              'crazyshit': lambda: video_source('crazyshit'), 'efukt': lambda: video_source('efukt')}
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', choices=list(checks))
    parser.add_argument('--onlyhaven', action='store_true')
    parser.add_argument('--output', type=pathlib.Path)
    parser.add_argument('--probe-balbums', action='store_true',
                        help='Explicit diagnostic probe of the inactive native Balbums routes')
    args = parser.parse_args()
    selected = [args.source or 'onlyhaven'] if args.source or args.onlyhaven else list(checks)
    for source in selected:
        if source == 'bunkr':
            bunkr(probe_balbums=args.probe_balbums)
        else:
            checks[source]()
    if args.output:
        args.output.write_text(json.dumps({'captured_at': datetime.now(timezone.utc).isoformat(),
            'environment': 'runner region must be recorded alongside this report; one region is not global health',
            'contracts': RESULTS, 'http': HTTP_EVIDENCE}, indent=2) + '\n')
    failures = [result for result in RESULTS if result['status'] == 'FAIL']
    inactive_count = sum(result['status'] == 'INACTIVE' for result in RESULTS)
    passed = sum(result['status'] == 'PASS' for result in RESULTS)
    print(f'{passed}/{passed + len(failures)} active contracts passed; '
          f'{inactive_count} inactive; no sources modified.')
    return bool(failures)


if __name__ == '__main__':
    sys.exit(main())
