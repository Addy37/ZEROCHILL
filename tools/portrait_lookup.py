from bs4 import BeautifulSoup
from audit_source_contracts import fetch, CONFIG, route, Metadata, url, re, html
def check(source, name, address, pattern):
    try:
        body = fetch(address,source)
        paths = set(url.urlsplit(a).path for a in Metadata(body,address).links if re.search(pattern,url.urlsplit(a).path))
        needle=r'(?i)test[\s_+\-]*subject'
        print(source, name, 'paths',len(paths),'matching links',[p for p in paths if re.search(needle, p)],'any mention',bool(re.search(needle,url.unquote(html.unescape(body)))))
        return body
    except Exception as e:
        print(source,name,type(e).__name__,getattr(e,'code',''))
        return ''
for source, key in [('crazyshit','series'),('crazyshit','categories'),('efukt','series'),('xmegadrive','categories')]:
    check(source,key,'https://'+('www.' if source=='xmegadrive' else '')+source+'.com/'+key+'/', r'/(?:categories|category|series)/.+')
for page in [1,2,3,4]:
    if not check('baddiehub',page,route('baddiehub','categoriesFirst' if page==1 else 'categoriesPage',page=page),r'/category/.+'):break
base=CONFIG['kaotic']['baseUrl']
body=check('kaotic','home',base,r'/categor')
for anchor in BeautifulSoup(body,'html.parser').select('a[href]'):
    link=url.urljoin(base,anchor['href'])
    if url.urlsplit(base).hostname==url.urlsplit(link).hostname and anchor.get_text(strip=True).lower()=='categories':
        check('kaotic','categories',link,r'/categor');break
