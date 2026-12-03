import xml.etree.ElementTree as ET, json, sys
xml=ET.parse(sys.argv[1])
rows=[]
for n in xml.iter():
    a=n.attrib
    row={k:a.get(k,'') for k in ['text','content-desc','clickable','scrollable','class','bounds','enabled','focused','selected']}
    if any([row['text'],row['content-desc'],row['clickable']=='true',row['scrollable']=='true']):
        row['class']=row['class'].split('.')[-1]
        rows.append(row)
with open(sys.argv[2],'w',encoding='utf-8') as f: json.dump(rows,f,ensure_ascii=False,indent=2)
for r in rows:
    if r['text'] or r['content-desc'] or r['clickable']=='true':
        print((r['clickable']+'\t'+r['bounds']+'\t'+r['text']+'\t'+r['content-desc']).encode('utf-8','replace').decode('utf-8','replace'))
