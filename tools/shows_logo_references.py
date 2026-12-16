from audit_source_contracts import CONFIG,fetch
from urllib.parse import urljoin,urlsplit
from urllib.request import urlopen,Request
from bs4 import BeautifulSoup
import pathlib,re
out=pathlib.Path("marks")
out.mkdir(exist_ok=True)
for source in ('crazyshit','efukt','kaotic','baddiehub','xmegadrive'):
    try:
        root=CONFIG.get(source,{}).get('baseUrl') or 'https://'+ ('www.' if source=='xmegadrive' else '')+source+'.com/'
        doc=BeautifulSoup(fetch(root,source),'html.parser')
        seen=set()
        for tag in doc.select('img, [class*=logo], [id*=logo], link[rel=stylesheet]'):
            path=tag.get('src') or tag.get('data-src') or tag.get('href') or ''
            if 'logo' not in str(tag.get('class',''))+str(tag.get('id',''))+path and not tag.find_parent(class_=re.compile('logo')): continue
            if not path and tag.name!='img':
                print(source,tag.name,tag.get('class'),tag.get('id'),tag.get_text(strip=True)[:21])
                continue
            u=urljoin(root,path)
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
