from audit_source_contracts import fetch,CONFIG,route
from bs4 import BeautifulSoup
from urllib.parse import urlsplit, urljoin, parse_qs, unquote
from urllib.request import Request, urlopen
import base64,re
def soup(body): return BeautifulSoup(body,"html.parser")
def reason(e): print(type(e).__name__,getattr(e,'code',''))
try:
    doc=soup(fetch('https://crazyshit.com/categories/','crazyshit'))
    for a in doc.select('a[href*="/category/"]'):
        path=urlsplit(a['href']).path
        if re.search('prod|animals|memes|^/category/cs', path+a.get_text(),re.I):
            print(path,a.get_text(strip=True)[:32],[(p.name,p.get('class',[])) for p in list(a.parents)[:5]])
    print('paths',list(dict.fromkeys(urlsplit(a['href']).path for a in doc.select('a[href*="/category/"]')))[:45])
except Exception as e: reason(e)
s='baddiehub'
cfg=CONFIG[s]
base=cfg['baseUrl']
def pages(address,pattern):
    doc=soup(fetch(address,s))
    return list(dict.fromkeys(urljoin(base,a['href']) for a in doc.select('a[href]') if urlsplit(urljoin(base,a['href'])).hostname==urlsplit(base).hostname and re.fullmatch(pattern,urlsplit(urljoin(base,a['href'])).path)))
cats=pages(route(s,'categoriesFirst'),r'/category/[^/]+/')
for cat in cats[:2]:
    for page in pages(cat,r'/[\w-]{18,}/')[:2]:
        try:
            doc=soup(fetch(page,s))
            print("direct",len(doc.select(cfg['selectors']['playableVideo'])),"frames",len(doc.select(cfg['selectors']['playableFrame'])))
            print('body',len(str(doc)),doc.body.get('class',[])[:5] if doc.body else None)
            for node in doc.select('iframe, video, source, [class*="player"], [id*="player"]')[:10]:
                print(node.name,str(node.get('class'))[:60],list(node.attrs)[:12],[(k,urlsplit(node[k]).hostname,urlsplit(node[k]).path[-14:]) for k in ['src','data-src'] if node.get(k)])
            print('tokens',[(k,str(doc).count(k)) for k in ['.mp4','player-x','.m3u8','iframe','base64','atob','<video']])
            for script in doc.select('script:not([src])'):
                if re.search(r'player|mp4|m3u8|iframe|video',script.get_text(),re.I):
                    print("script",len(script.get_text()),re.findall(r'\b[\w$]{2,32}(?=\s*[:=(])',script.get_text())[:25])
            for f in doc.select(cfg['selectors']['playableFrame'])[:1]:
                payload=base64.b64decode(parse_qs(urlsplit(f['src']).query)['q'][0].replace(' ','+')).decode()
                tag=parse_qs(payload).get('tag',[unquote(payload)])[0]
                print('tag keys',list(parse_qs(payload))[:4],len(tag))
                doc=soup(tag)
            for item in doc.select('source[src],video[src]')[:2]:
                media=item['src']
                parts=urlsplit(media)
                print("media",parts.scheme,parts.hostname,parts.path[-4:],list(parse_qs(parts.query))[:4],item.get('type'))
                if parts.scheme!='https' or not parts.hostname or not parts.hostname.endswith(('.com','.net','.org','.io','.cc','.to','.tv','.xxx','.co','.xyz','.me','.site','.cdn','.video')): continue
                try:
                    with urlopen(Request(media,headers={'User-Agent':cfg['userAgent'],'Referer':page,'Range':'bytes=0-63'}),timeout=10) as r:
                        print(r.status,r.headers.get('Content-Type'),r.headers.get('Content-Range'),r.read(12)[4:8]==b'ftyp')
                except Exception as e: reason(e)
        except Exception as e: reason(e)
