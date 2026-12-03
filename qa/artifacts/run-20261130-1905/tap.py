import json,sys
d=json.load(open(sys.argv[1],encoding='utf-8'))
for r in d:
    if r.get('text') in ['السجل','العروض','المحلات','الأسبوع','اليوم']:
        b=r['bounds']
        # parse [x1,y1][x2,y2]
        import re; m=re.findall(r'\d+',b); x1,y1,x2,y2=map(int,m); print(r['text'], (x1+x2)//2,(y1+y2)//2)
