# Reconstruct a previously owner-signed APK from an exact unsigned build and public delta.
# No private key or signing credentials are present in this workflow.
import base64,hashlib,io,pathlib,struct,sys,zipfile,zlib
a=pathlib.Path(sys.argv[1]).read_bytes()
assert hashlib.sha256(a).hexdigest()=="1c1213b07b740cd3a17c11ffa67dc58ad5c2d6ee75a27c5f82eb2bbb429f06f5"
z=zipfile.ZipFile(io.BytesIO(a))
def digest(s):return base64.b64encode(hashlib.sha256(s).digest())
def line(b):
    out=b[:70]+b'\r\n';b=b[70:]
    while b:out+=b' '+b[:69]+b'\r\n';b=b[69:]
    return out
sections=[];sig=[]
for n in sorted(z.namelist()):
    head=line(b'Name: '+n.encode())
    section=head+line(b'SHA-256-Digest: '+digest(z.read(n)))+b'\r\n'
    sections.append(section);sig.append(head+line(b'SHA-256-Digest: '+digest(section))+b'\r\n')
mf=b'Manifest-Version: 1.0\r\n\r\n'+b''.join(sections)
sf=b'Signature-Version: 1.0\r\nCreated-By: 1.0 (Android)\r\n'+line(b'SHA-256-Digest-Manifest: '+digest(mf))+b'X-Android-APK-Signed: 2, 3\r\n\r\n'+b''.join(sig)
def compress(v):
    c=zlib.compressobj(9,zlib.DEFLATED,-15);return c.compress(v)+c.flush()
a+=compress(mf)+compress(sf)
p=zlib.decompress(base64.b64decode(pathlib.Path(sys.argv[2]).read_text()))
i=0;out=bytearray()
while i<len(p):
    op=p[i:i+1];i+=1
    if op==b'C':
        off,n=struct.unpack_from('>II',p,i);i+=8
        assert off+n<=len(a)
        out.extend(a[off:off+n])
    elif op==b'L':
        n=struct.unpack_from('>I',p,i)[0];i+=4
        assert i+n<=len(p)
        out.extend(p[i:i+n]);i+=n
    else:raise ValueError('bad patch')
    assert len(out)<=4861008
assert len(out)==4861008
assert hashlib.sha256(out).hexdigest()=="d940c73155e86714c88c74b4c9ee4287ca42ada2ac779d3d90267c5ebe005d5d"
pathlib.Path(sys.argv[3]).write_bytes(out)
