"""Group actual resolved artifacts without dropping distinct inputs."""
import hashlib
import re
from pathlib import Path


def require_unique(records):
    seen=set()
    for record in records:
        key=(record['kind'],record['component'])
        if key in seen:
            raise ValueError('duplicate_component kind='+key[0]+' component='+key[1])
        seen.add(key)


def group_artifacts(lines):
    groups={}
    for line in lines:
        coordinate,name,kind,extension,classifier,path=line.split('\t')
        if not re.fullmatch(r'[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:[A-Za-z0-9_.+-]+',coordinate):
            raise ValueError('invalid_coordinate')
        if not all(re.fullmatch(r'[A-Za-z0-9_.+-]+',x) for x in (name,kind,extension)) or not re.fullmatch(r'[A-Za-z0-9_.+-]*',classifier):
            raise ValueError('invalid_artifact_identity component='+coordinate)
        file=Path(path)
        if not re.fullmatch(r'[A-Za-z0-9_.+-]+',file.name):
            raise ValueError('invalid_artifact_filename component='+coordinate)
        digest=hashlib.sha256(file.read_bytes()).hexdigest()
        identity=(name,kind,extension,classifier)
        group=groups.setdefault(coordinate,{})
        item=group.get(identity)
        if item is not None:
            if item['sha256']!=digest or item['filename']!=file.name:
                raise ValueError('conflicting_artifact component='+coordinate+' identity='+':'.join(identity))
            item['occurrences']+=1
        else:
            group[identity]={'name':name,'type':kind,'extension':extension,'classifier':classifier,
                             'filename':file.name,'sha256':digest,'occurrences':1,'file':file}
    return [(coordinate,[items[k] for k in sorted(items)]) for coordinate,items in sorted(groups.items())]


def verify_packaged_evidence(z,records):
    require_unique([r for r in records if 'kind' in r])
    names=z.namelist()
    referenced={}
    for record in records:
        for item in record['evidence']:
            path=item['path']
            if not path or path.startswith('/') or '..' in Path(path).parts or '\\' in path:
                raise ValueError('invalid_notice_path')
            digest=item['sha256']
            if not re.fullmatch(r'[0-9a-f]{64}',digest):
                raise ValueError('invalid_notice_digest')
            previous=referenced.setdefault(path,digest)
            if previous!=digest:
                raise ValueError('conflicting_notice_digest')
            entry='assets/trial-notices/'+path
            if names.count(entry)!=1 or hashlib.sha256(z.read(entry)).hexdigest()!=digest:
                raise ValueError('packaged_notice_hash_mismatch')
        if record.get('kind')=='android':
            artifacts=record['artifacts']
            identities=set()
            if not artifacts: raise ValueError('missing_artifacts')
            for artifact in artifacts:
                key=tuple(artifact[x] for x in ('name','type','extension','classifier'))
                if key in identities or not re.fullmatch(r'[0-9a-f]{64}',artifact['sha256']) or artifact['occurrences']<1:
                    raise ValueError('invalid_packaged_artifact_inventory')
                identities.add(key)
                for item in artifact['evidence']:
                    if item not in record['evidence']:
                        raise ValueError('unbound_artifact_notice')
            if sorted({x for a in artifacts for x in a['nativeInputs']})!=record['nativeInputs']:
                raise ValueError('native_input_inventory_mismatch')
