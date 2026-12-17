"""Read the pinned upstream suites without line-ending normalization or Unicode loss."""
from pathlib import Path
import csv, json, hashlib, re
from collections import Counter

root=Path(__file__).resolve().parent
states={"Data state":"Data","PLAINTEXT state":"PLAINTEXT","RCDATA state":"Rcdata",
        "RAWTEXT state":"Rawtext","Script data state":"ScriptData","CDATA section state":"CdataSection"}

def files():
    with (root/'suites.tsv').open() as f:
        rows=list(csv.DictReader(f,delimiter='\t'))
    seen=set()
    for r in rows:
        kind=r["Suite"]
        p=root/'inputs'/kind/Path(r['Path']).name
        if p in seen: raise ValueError(f"duplicate {p}")
        seen.add(p)
        raw=p.read_bytes()
        sha=hashlib.sha1(f'blob {len(raw)}\0'.encode()+raw).hexdigest()
        if sha!=r['Git-Blob'] or len(raw)!=int(r['Bytes']):raise ValueError(f"changed {p}")
        yield kind,p.name,raw.decode('utf8')
    have=set((root/'inputs/tokenizer').glob('*.test'))|set((root/'inputs/wpt').glob('*.dat'))
    assert seen==have and len(seen)==76

def expand(v):
    if isinstance(v,str):
        return re.sub(r'\\u([A-Fa-f0-9]{4})',lambda m:chr(int(m[1],16)),v)
    if isinstance(v,list):return [expand(x) for x in v]
    if isinstance(v,dict):return {expand(k):expand(a) for k,a in v.items()}
    return v

def units(s):
    return s.encode('utf-16be','surrogatepass')

def canonical(s):
    return units(s).decode('utf-16be','surrogatepass')

def tokens(name,data):
    data=json.loads(data)
    xml=name=='xmlViolation.test'
    key="xmlViolationTests" if xml else "tests"
    assert list(data)==[key] and data[key]
    for i,case in enumerate(data[key],1):
        src,out=case['input'],case['output']
        if case.get('doubleEscaped'):
            src,out=expand(src),expand(out)
        src=canonical(src)
        out=json.loads(json.dumps(out,ensure_ascii=True))
        assert not (set(case)-{'description','input','output','initialStates','doubleEscaped','lastStartTag','errors'}),case
        for state in case.get('initialStates',['Data state']):
            yield dict(suite='tokenizer',file=name,index=i,id=f'{name}:{i}:{states[state]}',
                       group='xml-coercion' if xml else 'html',mode=states[state],last=case.get('lastStartTag'),
                       description=case['description'],src=src,expected=out,errors=case.get("errors",[]))

def trees(name,data):
    # Only the last file separator is removed. Preserve CR, NUL and blank lines inside cases.
    assert data.endswith('\n')
    body=data[:-1]
    if body.endswith('\n'): body=body[:-1]
    blocks=re.split(r'\n\n(?=#(?:description|data)\n)',body)
    assert len(blocks)==len(re.findall(r'^#data$',data,re.M))==len(re.findall(r'^#document$',data,re.M))
    for i,block in enumerate(blocks,1):
        marks=list(re.finditer(r'^#([a-z-]+)(?:\n|$)',block,re.M))
        labels=[x[1] for x in marks]
        allowed=['description','data','errors','new-errors','document-fragment','script-off','script-on','document']
        assert labels==[n for n in allowed if n in labels] and {'data','errors','document'}<=set(labels),labels
        parts={}
        for j,m in enumerate(marks):
            field=block[m.end():marks[j+1].start()] if j+1<len(marks) else block[m.end():]
            if j+1<len(marks) and field:
                assert field.endswith('\n')
                field=field[:-1]
            parts[m[1]]=field
        context=parts.get('document-fragment')
        flag='on' if 'script-on' in parts else 'off' if 'script-off' in parts else 'both'
        assert not ('script-on' in parts and 'script-off' in parts)
        assert not parts.get('script-on') and not parts.get('script-off')
        assert parts['document'].startswith('| '), (name,i,repr(parts['document']))
        yield dict(suite='wpt',file=name,index=i,id=f'{name}:{i}',mode=flag,context=context,
                   group='fragment' if context else 'document',description=parts.get('description',''),
                   src=parts['data'],expected=parts['document'],errors=parts["errors"].split('\n') if parts["errors"] else [],
                   new_errors=parts.get("new-errors","").split('\n') if parts.get("new-errors") else [])

def corpus():
    items=[]
    for kind,name,text in files():
        items.extend((tokens if kind=='tokenizer' else trees)(name,text))
    assert len(items)==len({r['id'] for r in items})==9023
    assert len({(r['file'],r['index']) for r in items if r['suite']=='tokenizer'})==6824
    assert Counter(c['mode'] for c in items if c['suite']=='wpt')=={'on':14,'off':28,'both':1931}
    return items

if __name__=='__main__':
    data=corpus()
    print(Counter(r['mode'] for r in data))
    print(Counter(r['group'] for r in data))
