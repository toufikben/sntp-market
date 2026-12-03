import xml.etree.ElementTree as ET, json, sys, io
sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding='utf-8')
xml = ET.parse(sys.argv[1])
rows=[]
for n in xml.iter():
    t=n.attrib.get('text','')
    d=n.attrib.get('content-desc','')
    c=n.attrib.get('clickable','false')
    cl=n.attrib.get('class','')
    b=n.attrib.get('bounds','')
    s=n.attrib.get('scrollable','false')
    if t or d or c=='true' or s=='true':
        rows.append({'text':t,'desc':d,'click':c,'scroll':s,'class':cl.split('.')[-1],'bounds':b})
json.dump(rows, sys.stdout, ensure_ascii=False)
