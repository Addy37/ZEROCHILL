"""Offline regressions for the active Bunkr and BaddieHub audit paths; never contact providers."""
import unittest
from unittest.mock import patch
import audit_source_contracts as audit


class ActiveBunkrAuditTest(unittest.TestCase):
    def setUp(self):
        audit.RESULTS.clear()
        audit.CACHE.clear()
        audit.HTTP_EVIDENCE.clear()

    def fetch(self, address, source='', **kwargs):
        if address.startswith('https://bunkrsearch.link/api/search'):
            page = int(audit.url.parse_qs(audit.url.urlsplit(address).query)['page'][0])
            return audit.json.dumps({'page': page, 'results': [
                {'album_slug': f'album_{page}', 'file_url': f'https://bunkr.cr/f/file_{page}'}]})
        if 'balbums' in address:
            raise audit.urllib.error.HTTPError(address, 403, 'checkpoint', {}, None)
        if '/a/' in address:
            return '<img src="https://static.scdn.st/thumb.png"><a href="https://bunkr.cr/v/file_1">file</a>'
        return '<video src="https://cdn.example/video.mp4"></video>'

    def test_default_audit_checks_active_index_album_and_media_without_balbums(self):
        with patch.object(audit, 'fetch', side_effect=self.fetch) as fetch:
            audit.bunkr()
        results = {r['contract']: r['status'] for r in audit.RESULTS}
        self.assertEqual('PASS', results['bunkr-index/active-search/pages-1-2'])
        self.assertEqual('INACTIVE', results['balbums/discover/pagination'])
        self.assertEqual('INACTIVE', results['balbums/search'])
        self.assertFalse(any('balbums' in request.args[0] for request in fetch.call_args_list))
        self.assertEqual('PASS', results['album/thumbnails/media-links'])
        self.assertEqual('PASS', results['media-detail/signed-or-direct-resolution'])

    def test_explicit_balbums_probe_reports_legacy_failures(self):
        with patch.object(audit, 'fetch', side_effect=self.fetch):
            audit.bunkr(probe_balbums=True)
        results = {r['contract']: r for r in audit.RESULTS}
        for contract in ('balbums/discover/pagination', 'balbums/search'):
            self.assertEqual('FAIL', results[contract]['status'])
            self.assertIn('403', results[contract]['reason'])

    def test_index_malformed_response_is_failure(self):
        with patch.object(audit, 'fetch', return_value='{"error":"unavailable"}'):
            audit.bunkr()
        self.assertEqual('FAIL', audit.RESULTS[0]['status'])

    def test_index_repeated_file_page_is_failure(self):
        with patch.object(audit, 'fetch', side_effect=lambda address, *args, **kw:
                '{"page":' + str(2 if 'page=2' in address else 1)
                + ',"results":[{"album_slug":"album_1"}]}'):
            audit.bunkr()
        self.assertEqual('FAIL', audit.RESULTS[0]['status'])
        self.assertIn('repeated first-page', audit.RESULTS[0]['reason'])


class BaddiePlayerTest(unittest.TestCase):
    base = "https://baddiehub.com/sample/"

    def inline(self, markup, wrapper='responsive-player'):
        return f'<div class="{wrapper}"><iframe srcdoc="{audit.html.escape(markup)}"></iframe></div>'

    def test_first_video_is_a_feed_card_not_an_alphabetical_navigation_link(self):
        listing = ('<a href="/about/">About</a><a href="/categories/"><img></a>'
                   '<a href="https://other.invalid/clip/"><img></a>'
                   '<a href="/z-clip/?tracking=1"><div><img></div></a>'
                   '<a href="/a-clip/"><img></a><a href="/z-clip/#again"><img></a>')
        self.assertEqual(list(audit.BaddieCards(listing, self.base).cards),
                         ['https://baddiehub.com/z-clip/', 'https://baddiehub.com/a-clip/'])

    def test_inline_resolves_relative_and_cdn_video_without_fetching(self):
        with patch.object(audit, 'fetch') as fetch:
            for src in ['/movie.mp4?token=one&amp;t=2', '//cdn.baddiehub.com/clip.webm']:
                audit.baddie_player(self.inline(f'<video><source src="{src}"></video>'), self.base)
            fetch.assert_not_called()

    def test_ad_frames_unsupported_and_untrusted_media_do_not_pass(self):
        for markup in [self.inline('<video src="/ad.mp4"></video>', 'ad'),
                       self.inline('<source src="/audio.mp4">'),
                       self.inline('<video src="https://other.invalid/ad.mp4"></video>'),
                       self.inline('<video src="//cdn.baddiehub.com:5000/ad.mp4"></video>'),
                       self.inline('<video src="/placeholder.webp"></video>'),
                       self.inline(' ' * (256 * 1024) + '<video src="/oversize.mp4"></video>')]:
            with self.assertRaises(ValueError):
                audit.baddie_player(markup, self.base)

    def test_preserves_direct_and_legacy_players(self):
        audit.baddie_player(self.inline('<video></video>') + '<video src="/direct.m4v"></video>', self.base)
        with patch.object(audit, 'fetch', return_value='<video src="/legacy.mp4"></video>') as fetch:
            audit.baddie_player('<iframe src="/player-x.php?q=example"></iframe>', self.base)
            fetch.assert_called_once_with('https://baddiehub.com/player-x.php?q=example', 'baddiehub')


if __name__ == '__main__':
    unittest.main()
