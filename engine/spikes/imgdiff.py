import sys, zlib, struct, numpy as np
def read_png(path):
    d=open(path,'rb').read()
    assert d[:8]==b'\x89PNG\r\n\x1a\n', path
    pos=8; idat=b''; w=h=bd=ct=None; interlace=0
    while pos<len(d):
        ln,typ=struct.unpack('>I4s',d[pos:pos+8]); data=d[pos+8:pos+8+ln]; pos+=12+ln
        if typ==b'IHDR': w,h,bd,ct,_,_,interlace=struct.unpack('>IIBBBBB',data)
        elif typ==b'IDAT': idat+=data
        elif typ==b'IEND': break
    assert bd==8 and interlace==0, (bd,interlace)
    ch={0:1,2:3,3:1,4:2,6:4}[ct]
    raw=zlib.decompress(idat)
    stride=w*ch
    out=np.zeros((h,stride),dtype=np.uint8)
    prev=np.zeros(stride,dtype=np.uint8)
    ip=0
    for y in range(h):
        f=raw[ip]; ip+=1
        line=np.frombuffer(raw[ip:ip+stride],dtype=np.uint8).copy(); ip+=stride
        if f==1:
            for x in range(ch,stride): line[x]=(int(line[x])+int(line[x-ch]))&255
        elif f==2: line=(line+prev)&255
        elif f==3:
            for x in range(stride):
                a=int(line[x-ch]) if x>=ch else 0
                line[x]=(int(line[x])+((a+int(prev[x]))>>1))&255
        elif f==4:
            for x in range(stride):
                a=int(line[x-ch]) if x>=ch else 0; b=int(prev[x]); c=int(prev[x-ch]) if x>=ch else 0
                p=a+b-c; pa=abs(p-a); pb=abs(p-b); pc=abs(p-c)
                pr=a if (pa<=pb and pa<=pc) else (b if pb<=pc else c)
                line[x]=(int(line[x])+pr)&255
        out[y]=line; prev=line
    img=out.reshape(h,w,ch)
    if ch==3: img=np.concatenate([img,np.full((h,w,1),255,np.uint8)],axis=2)
    if ch==1: img=np.repeat(img,4,axis=2)
    return img
def cmp(a,b):
    A=read_png(a); B=read_png(b)
    print('A',a,A.shape,'B',b,B.shape)
    if A.shape!=B.shape:
        print('  SHAPE DIFF'); return
    # compare on white background
    def flat(X):
        al=X[:,:,3:4].astype(np.float32)/255.0
        # PNG from cairo may be premultiplied? tiny_skia RGBA unpremultiplied. composite over white
        return X[:,:,:3].astype(np.float32)*al+255.0*(1-al)
    FA=flat(A); FB=flat(B)
    diff=np.abs(FA-FB)
    mae=diff.mean(); frac=(diff.max(axis=2)>16).mean()
    print(f'  MAE={mae:.3f} pixels_over_16={frac*100:.2f}% max={diff.max():.1f}')
if __name__=='__main__':
    import glob
    if len(sys.argv)==3: cmp(sys.argv[1],sys.argv[2])
