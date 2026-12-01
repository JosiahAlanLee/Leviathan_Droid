#pragma once
#include <array>
#include <atomic>
#include <cstdint>
#include <cstddef>
#include <limits>

namespace ld {
// Exactly one callback writer; any number of readers/control callers.
// Control tickets identify an enable/disable or stream lifetime. All fields
// are seq_cst atomics; a bounded read rejects an overlapping publication.
// No lock, allocation, retry loop or JNI call on the callback path.
template<typename T, size_t N>
class SnapshotMailbox {
    static_assert(std::atomic<T>::is_always_lock_free,"payload must be lock-free");
    static_assert(std::atomic<uint64_t>::is_always_lock_free,"revision must be lock-free");
    static_assert(std::atomic<int64_t>::is_always_lock_free,"timestamp must be lock-free");
    std::atomic<uint64_t> control{0},revision{0},publishedTicket{0};
    std::atomic<int64_t> stamp{0};
    std::array<std::atomic<T>,N> values{};
public:
    uint64_t ticket()const{return control.load();}
    static bool enabled(uint64_t t){return (t&1)!=0;}
    // Non-RT callers only. Increment even if enabled state is unchanged:
    // re-arming must await a fresh callback.
    void setEnabled(bool on){
        auto old=control.load();
        while(!control.compare_exchange_weak(old,((old+2)&~uint64_t(1))|uint64_t(on))){}
    }
    // Non-RT stream lifecycle, preserves requested enabled state.
    void invalidate(){
        auto old=control.load();
        while(!control.compare_exchange_weak(old,old+2)){}
    }
    void publish(uint64_t t,const std::array<T,N>& v,int64_t when){
        if(!enabled(t)||control.load()!=t||when<=0)return;
        revision.fetch_add(1);
        for(size_t i=0;i<N;++i)values[i].store(v[i]);
        stamp.store(when);publishedTicket.store(t);
        revision.fetch_add(1);
    }
    // Single writer only (reference tone etc.). Avoid repeatedly writing
    // the revision when there is nothing to clear.
    void clearPublished(){
        if(stamp.load()==0)return;
        revision.fetch_add(1);stamp.store(0);revision.fetch_add(1);
    }
    bool read(std::array<T,N>& out,int64_t now,int64_t maxAge)const{
        auto t=control.load();if(!enabled(t))return false;
        auto before=revision.load();if(before&1)return false;
        auto when=stamp.load();
        if(when<=0||when>now||maxAge<0||now-when>maxAge||publishedTicket.load()!=t)return false;
        std::array<T,N> tmp{};
        for(size_t i=0;i<N;++i)tmp[i]=values[i].load();
        if(revision.load()!=before||control.load()!=t)return false;
        out=tmp;return true;
    }
};
}
