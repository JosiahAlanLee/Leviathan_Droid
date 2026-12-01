#include "../app/src/main/cpp/snapshot_mailbox.hpp"
#include <cassert>
#include <iostream>
#include <thread>
#include <vector>
using ld::SnapshotMailbox;
int main(){
    SnapshotMailbox<int,15> mod;
    std::array<int,15> v{},out{};
    v.fill(23);out.fill(-99);
    assert(!mod.read(out,1000,100));
    mod.setEnabled(true);auto old=mod.ticket();
    assert(!mod.read(out,1000,100));
    mod.publish(old,v,1000);
    assert(mod.read(out,1100,100)&&out==v);
    assert(!mod.read(out,1101,100));assert(!mod.read(out,999,100));
    mod.invalidate();assert(!mod.read(out,1100,100));
    mod.publish(old,v,1100);assert(!mod.read(out,1100,100));
    mod.publish(mod.ticket(),v,1100);assert(mod.read(out,1100,100));
    mod.setEnabled(false);assert(!mod.read(out,1100,100));
    mod.setEnabled(true);assert(!mod.read(out,1100,100));
    mod.publish(mod.ticket(),v,1100);mod.clearPublished();
    assert(!mod.read(out,1100,100));
    SnapshotMailbox<uint32_t,1> lan;
    lan.setEnabled(true);lan.publish(lan.ticket(),{0xff00a500u},1);
    std::array<uint32_t,1> word{};
    assert(lan.read(word,1,10)&&word[0]==0xff00a500u);
    lan.invalidate();assert(!lan.read(word,1,10));
    // Exercise the actual mailbox implementation across simulated callback,
    // re-arm/restart, and concurrent worker readers. A successful read must
    // contain one complete generation, never a mixture of payloads.
    std::atomic<bool> done{false};
    std::atomic<unsigned> reads{0};
    mod.setEnabled(true);
    std::thread writer([&]{
        for(int i=1;i<=100000;++i){
            auto t=mod.ticket();
            std::array<int,15> payload{};
            for(int j=0;j<15;++j)payload[j]=i*16+j;
            mod.publish(t,payload,i);
            if(i%31==0)mod.clearPublished();
        }
        done.store(true);
    });
    std::thread control([&]{
        for(int i=0;i<10000&&!done.load();++i){
            if(i%3==0)mod.invalidate();
            else {mod.setEnabled(false);mod.setEnabled(true);}
        }
    });
    std::vector<std::thread> readers;
    for(int k=0;k<2;k++)readers.emplace_back([&]{
        do{
            std::array<int,15> p{};
            if(mod.read(p,100000,100000)){
                assert(p[0]>0&&p[0]%16==0);
                for(int i=1;i<15;++i)assert(p[i]==p[0]+i);
                reads.fetch_add(1,std::memory_order_relaxed);
            }
        }while(!done.load());
    });
    writer.join();control.join();for(auto& r:readers)r.join();
    mod.setEnabled(true);v.fill(5);mod.publish(mod.ticket(),v,100001);
    assert(mod.read(out,100001,1)&&out==v);
    std::cout<<"Snapshot mailbox lifetime, stale ticket, expiry and concurrent payload tests passed; coherent reads: "<<reads.load()<<"\n";
}
