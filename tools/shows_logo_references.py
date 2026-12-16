from audit_source_contracts import CONFIG,fetch
from urllib.parse import urljoin,urlsplit
from urllib.request import urlopen,Request
from bs4 import BeautifulSoup
import pathlib,re
out=pathlib.Path("marks")
out.mkdir(exist_ok=True)
for source in ('crazyshit','efukt'):
    try:
        root=CONFIG.get(source,{}).get('baseUrl') or 'https://'+ ('www.' if source=='xmegadrive' else '')+source+'.com/'
        doc=BeautifulSoup(fetch(root,source),'html.parser')
        seen=set()
        paths=[]
        for link in doc.select('link[rel=stylesheet]')[:10]:
            path=urljoin(root,link['href'])
            if urlsplit(path).hostname not in (source+'.com','www.'+source+'.com','static.'+source+'.com'): continue
            try: css=fetch(path,source)
            except Exception: continue
            files=re.findall(r"url\(['\"]?([^)'\"]+)",css)
            print(source,urlsplit(path).path, [urlsplit(f).path[-34:] for f in files if 'logo' in f or 'sprite' in f][:6])
            paths += [urljoin(path,f) for f in files if 'logo' in f or 'sprite' in f]
        for tag in doc.select('header img, a[href="/"] img, img[src*=logo]')[:5]:
            paths.append(urljoin(root,tag.get('src','')))
        for u in paths:
            parts=urlsplit(u)
            if u in seen or not re.search(r'\.(png|svg|webp|jpe?g|gif)$',parts.path,re.I): continue
            seen.add(u)
            print(source,parts.hostname,parts.path[-52:])
            if parts.scheme!='https' or not (parts.hostname==source+'.com' or parts.hostname.endswith('.'+source+'.com')): continue
            with urlopen(Request(u,headers={'Referer':root,'User-Agent':'Mozilla/5.0'}),timeout=8) as resp:
                data=resp.read(650000)
                if len(data)<650000 and resp.headers.get_content_type().startswith('image/'):
                    (out/(source+str(len(seen))+pathlib.Path(parts.path).suffix)).write_bytes(data)
            if len(seen)>2: break
    except Exception as e: print(source,type(e).__name__,getattr(e,'code',''))
