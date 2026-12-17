from corpus import units
import re

NS={'http://www.w3.org/1999/xhtml':'','http://www.w3.org/2000/svg':'svg ','http://www.w3.org/1998/Math/MathML':'math '}

def coalesce(out):
    result=[]
    for t in out:
        if t[0]=='Character':
            if not t[1]:continue
            if result and result[-1][0]=='Character':
                result[-1][1]+=t[1]
                continue
        result.append(t.copy())
    return result

def tokenizer(rows):
    out=[]
    for t in rows:
        k=t[0]
        if k=='StartTag':
            _,name,pairs,closed=t
            # Duplicate attributes must remain observable. Do not silently drop them via dict().
            attrs=dict(pairs)
            if len(attrs)!=len(pairs):attrs=pairs
            out.append([k,name,attrs]+([True] if closed else []))
        elif k in {'Character','EndTag','DOCTYPE','Comment','Other','ProcessingInstruction'}:out.append(t)
        else:raise ValueError(t)
    return coalesce(out)

def attr_pair(attr):
    if len(attr)==2:return attr
    key,value,uri,local=attr
    prefix={'http://www.w3.org/1999/xlink':'xlink','http://www.w3.org/XML/1998/namespace':'xml',
            'http://www.w3.org/2000/xmlns/':'xmlns'}[uri]
    assert key==prefix+':'+local or key==local==prefix=='xmlns'
    return [prefix+' '+local,value]

def tree(nodes,project_template=False,normalize=True):
    # WPT calls normalize(), orders attributes by UTF-16, and skips data-skip subtrees.
    # Only the secondary projection treats ordinary template children as a content fragment.
    out=[]
    depth_limit=None
    markers=[]
    pending=None
    def flush():
        nonlocal pending
        if pending:
            pad,text=pending
            if text:out.append(pad+'"'+text+'"')
            pending=None
    for idx,node in enumerate(nodes):
        kind,d,*rest=node
        if depth_limit is not None and d>depth_limit:continue
        depth_limit=None
        while markers and markers[-1]>=d:markers.pop()
        pad='| '+'  '*(d+len(markers))
        if kind in {'text','data','cdata'}:
            if not normalize or (pending and pending[0]!=pad):flush()
            if pending is None:pending=[pad,'']
            pending[1]+=rest[0]
            continue
        flush()
        if kind=='element':
            tag,ns,attrs=rest
            attrs=[attr_pair(a) for a in attrs]
            if any(k=='data-skip' for k,_ in attrs):
                depth_limit=d
                continue
            out.append(pad+'<'+NS[ns]+tag+'>')
            for k,v in sorted(attrs,key=lambda pair:units(pair[0])):
                out.append(pad+'  '+k+'="'+v+'"')
            if (project_template and tag=='template' and not NS[ns] and
                (idx+1==len(nodes) or nodes[idx+1]!=['content',d+1])):
                out.append(pad+'  content')
                markers.append(d)
        elif kind=='content':out.append(pad+'content')
        elif kind=='pi':out.append(pad+'<?'+rest[0]+' '+rest[1]+'?>')
        elif kind=='comment':out.append(pad+'<!-- '+rest[0]+' -->')
        elif kind=='doctype':
            name,pub,sysid=rest
            identifiers=' "'+pub+'" "'+sysid+'"' if name and (pub or sysid) else ''
            out.append(pad+'<!DOCTYPE '+name+identifiers+'>')
        elif kind=='other':out.append(pad+'[unsupported '+rest[0]+'] '+rest[1])
        else:raise ValueError(node)
    flush()
    return '\n'.join(out)


def expected(t):
    if t['suite']=='tokenizer':
        return [[e['code'],e['line'],e['col'],e['line'],e['col']] for e in t['errors']]
    result=[]
    for e in t['new_errors']:
        m=re.fullmatch(r'\((\d+):(\d+)(?:-(\d+):(\d+))?\) (\S+)',e)
        assert m,e
        result.append([m[5],int(m[1]),int(m[2]),int(m[3] or m[1]),int(m[4] or m[2])])
    return result
