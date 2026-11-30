#!/usr/bin/env python3
"""Create labeled training data from phase-aligned single-cycle PCM16 WAVs.
Manifest CSV (no header): path,x,y,z,w. One cycle per file, >=32 samples.
Paths relative to manifest. Only first eight harmonics are retained.
"""
import argparse,csv,math,pathlib,struct,wave
def main():
    p=argparse.ArgumentParser();p.add_argument("manifest");p.add_argument("output");a=p.parse_args()
    root=pathlib.Path(a.manifest).resolve().parent
    with open(a.manifest,newline="") as src,open(a.output,"w",newline="") as dst:
        out=csv.writer(dst)
        for row in csv.reader(src):
            if not row:continue
            name,*vals=row
            if len(vals)!=4:raise ValueError("expected path,x,y,z,w")
            latent=[float(v) for v in vals]
            if any(not 0<=v<=1 for v in latent):raise ValueError("latent outside [0,1]")
            with wave.open(str(root/name),"rb") as w:
                n=w.getnframes()
                if w.getnchannels()!=1 or w.getsampwidth()!=2 or not 32<=n<=65536:raise ValueError("mono PCM16 single cycle, 32..65536 samples")
                samples=struct.unpack("<"+str(n)+"h",w.readframes(n))
            coeff=[]
            for h in range(1,9):
                coeff.extend([2/n*sum(v/32768*math.sin(2*math.pi*h*i/n) for i,v in enumerate(samples)),
                              2/n*sum(v/32768*math.cos(2*math.pi*h*i/n) for i,v in enumerate(samples))])
            norm=sum(abs(v) for v in coeff)
            if norm>.85:coeff=[v*.85/norm for v in coeff]
            out.writerow(latent+coeff)
if __name__=="__main__": main()
