#include "../app/src/main/cpp/synth.hpp"
#include <cassert>
#include <iostream>
#include <memory>
#include <vector>
int main(){
    ld::RecurrentState a,b;
    std::array<float,4> x{.1f,.8f,.3f,.9f},y{.9f,.2f,.7f,.1f};
    for(int i=0;i<100;i++)a.advance(x,.01,1);
    for(int i=0;i<100;i++)b.advance(y,.01,1);
    auto c=a.advance(y,.01,1),d=b.advance(y,.01,1);
    float diff=0;for(int j=0;j<4;j++){assert(std::isfinite(c[j])&&c[j]>=0&&c[j]<=1);diff+=std::abs(c[j]-d[j]);}
    assert(diff>.05);
    assert(a.advance(x,.01,0)==x);
    a.reset();b.reset();assert(a.advance(x,.01,1)==b.advance(x,.01,1));
    auto p=std::make_unique<ld::Synth>(),q=std::make_unique<ld::Synth>();
    for(auto* s:{p.get(),q.get()})for(int part=0;part<4;part++){
        s->event({0xc0|part,6,0});s->event({0x100|part,9,9});s->event({0x100|part,43,127});
        for(int n=0;n<8;n++)s->event({0x90|part,40+part*4+n,100});
    }
    std::vector<float> l(16384),r(16384);p->render(l.data(),8192);
    for(int i=0;i<8192;){int n=std::min(31,8192-i);q->render(r.data()+i*2,n);i+=n;}
    double energy=0;for(size_t i=0;i<l.size();i++){
        assert(std::isfinite(l[i])&&std::abs(l[i])<=.80001f);
        assert(std::abs(l[i]-r[i])<1e-6);energy+=l[i]*l[i];
    }assert(energy>.001);
    assert(p->traceVersion()>0);float traceEnergy=0;
    for(int i=0;i<128;i++){float v=p->trace(0,i);assert(std::isfinite(v));traceEnergy+=v*v;}
    assert(traceEnergy>0);
    p->panic();p->render(l.data(),8192);for(float v:l)assert(v==0);
    for(int i=0;i<128;i++)assert(p->trace(0,i)==0);
    std::cout<<"Recurrent state, scope, partition and panic tests passed\n";
}
