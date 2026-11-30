#pragma once
#include "timeline.hpp"
#include <atomic>
namespace ld {
// A single serialized JNI producer owns the ledger. Normal events remain
// sample-scheduled in the separate clock lane. The published snapshot is
// used only for overload recovery; no lock or unbounded spin in callback.
class TransportJournal {
    MidiClock ledger;
    std::atomic<uint64_t> revision{0},serial{0};
    std::atomic<int64_t> last{0},anchor{0},period{0};
    std::atomic<unsigned> packed{0};
    void publish(uint64_t seq){
        auto s=ledger.snapshot();
        revision.fetch_add(1); // odd; all fields are seq_cst atomics
        last.store(s.last);anchor.store(s.anchor);period.store(s.periodNs);
        packed.store(s.nextTick|(s.positionTick<<7)|(s.valid<<14)|(unsigned(s.running)<<18));
        serial.store(seq);
        revision.fetch_add(1); // even
    }
public:
    void record(int status,int a,int b,int64_t ns,uint64_t seq){
        ledger.message(status,a,b,ns);publish(seq);
    }
    void reset(uint64_t seq){ledger.reset();publish(seq);}
    ClockSnapshot producerSnapshot()const{return ledger.snapshot();}
    bool trySnapshot(ClockSnapshot& s,uint64_t& seq)const{
        uint64_t before=revision.load();if(before&1)return false;
        auto l=last.load(),a=anchor.load(),p=period.load();
        unsigned v=packed.load();uint64_t n=serial.load();
        if(revision.load()!=before)return false;
        s={l,a,p,v&127,(v>>7)&127,(v>>14)&15,bool((v>>18)&1)};
        seq=n;return true;
    }
};
template<unsigned N> class EventRing {
    std::array<TimedEvent,N> entries{};
    std::atomic<unsigned> head{0},tail{0};
public:
    bool push(TimedEvent e){
        unsigned h=head.load(std::memory_order_relaxed),next=(h+1)%N;
        if(next==tail.load(std::memory_order_acquire))return false;
        entries[h]=e;head.store(next,std::memory_order_release);return true;
    }
    unsigned snapshotHead()const{return head.load(std::memory_order_acquire);}
    bool popUntil(unsigned limit,TimedEvent& e){
        unsigned t=tail.load(std::memory_order_relaxed);
        if(t==limit)return false;
        e=entries[t];tail.store((t+1)%N,std::memory_order_release);return true;
    }
    void reset(){head.store(0);tail.store(0);} // only with consumer stopped
};
inline bool earlier(const TimedEvent& a,const TimedEvent& b){
    return a.ns<b.ns||(a.ns==b.ns&&a.seq<b.seq);
}
}
