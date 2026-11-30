#!/usr/bin/env python3
"""Train a bounded 4 -> 16 -> 16 spectral decoder using PyTorch.
Input CSV: x,y,z,w,sin1,cos1,...,sin8,cos8 (numeric, no header).
Output: fixed little-endian LDN1 data file. No Python runtime on Android.
"""
import argparse
import csv
import math
import pathlib
import struct
import zlib

import torch


def synthetic(n, seed):
    g = torch.Generator().manual_seed(seed)
    u = torch.rand((n, 4), generator=g)
    x,y,z,q = u.unbind(1)
    coeff = []
    for h in range(1,9):
        form = 1/(1+((h-(1+6*x))*.6)**2)
        amp = (.10+.65*form)*(1-y*.6*(h%2==0))/(h**(.45+q*.95))
        phase = 2*math.pi*(z-.5)*(h-1)/7
        coeff.extend((amp*torch.cos(phase),amp*torch.sin(phase)))
    return u,torch.stack(coeff,dim=1)


def read_csv(path):
    rows=[]
    with open(path,newline="") as f:
        for r in csv.reader(f):
            if not r: continue
            if len(r)!=20: raise ValueError("Each row must contain 4 latent values and 16 coefficients")
            rows.append([float(v) for v in r])
    t=torch.tensor(rows,dtype=torch.float32)
    if len(rows)<32 or not torch.isfinite(t).all(): raise ValueError("Need >=32 finite rows")
    if (t[:,:4]<0).any() or (t[:,:4]>1).any() or (t[:,4:].abs()>1).any():
        raise ValueError("Latents must be in [0,1], coefficients in [-1,1]")
    return t[:,:4],t[:,4:]


def export(model,path):
    w=[]
    for layer in (model[0],model[2]):
        w.extend(layer.weight.detach().cpu().flatten().tolist())
        w.extend(layer.bias.detach().cpu().tolist())
    if len(w)!=352 or any(not math.isfinite(v) or abs(v)>8 for v in w):
        raise ValueError("Invalid weights; decrease learning rate")
    raw=b"LDN1"+struct.pack("<352f",*w)
    pathlib.Path(path).write_bytes(raw+struct.pack("<I",zlib.crc32(raw)))


def main():
    p=argparse.ArgumentParser()
    p.add_argument("--csv")
    p.add_argument("--output",default="spectral.ldn")
    p.add_argument("--device",default="auto")
    p.add_argument("--epochs",type=int,default=400)
    p.add_argument("--seed",type=int,default=27)
    a=p.parse_args()
    if a.epochs<1: p.error("epochs must be positive")
    torch.manual_seed(a.seed)
    dev=("cuda" if torch.cuda.is_available() else "cpu") if a.device=="auto" else a.device
    u,y=read_csv(a.csv) if a.csv else synthetic(4096,a.seed)
    g=torch.Generator().manual_seed(a.seed)
    perm=torch.randperm(len(u),generator=g)
    split=max(1,int(len(u)*.8))
    train,val=perm[:split],perm[split:]
    x=(2*u-1).to(dev);y=y.to(dev);train=train.to(dev);val=val.to(dev)
    model=torch.nn.Sequential(torch.nn.Linear(4,16),torch.nn.Tanh(),torch.nn.Linear(16,16)).to(dev)
    opt=torch.optim.Adam(model.parameters(),lr=.004)
    def loss(indices):
        return torch.nn.functional.mse_loss(model(x[indices]),y[indices])
    with torch.no_grad(): initial=float(loss(val))
    for epoch in range(a.epochs):
        order=train[torch.randperm(len(train),generator=g).to(dev)]
        for batch in order.split(128):
            opt.zero_grad();l=loss(batch);l.backward();opt.step()
    with torch.no_grad(): final=float(loss(val))
    export(model,a.output)
    print(f"{dev}: held-out coefficient MSE {initial:.8f} -> {final:.8f}; {a.output}")
if __name__=="__main__": main()
