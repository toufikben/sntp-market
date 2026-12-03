import json,sys
d=json.load(open(sys.argv[1],encoding='utf-16'))
for r in d:
    t=r.get('text',''); desc=r.get('desc',''); click=r.get('click'); b=r.get('bounds','')
    if t or desc or click=='true':
        sys.stdout.buffer.write(f"{click}\t{b}\t{t}\t{desc}\n".encode('utf-8'))
