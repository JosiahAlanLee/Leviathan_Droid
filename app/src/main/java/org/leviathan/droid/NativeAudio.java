package org.leviathan.droid;
final class NativeAudio {
    static { System.loadLibrary("leviathan"); }
    static synchronized native boolean setUserFrames(short[] frames);
    static synchronized native boolean setModel(float[] model);
    static synchronized native int peakLoad();
    static synchronized native float[] scope();
    static synchronized native void setModBusEnabled(boolean enabled);
    static synchronized native void setLanEnabled(boolean enabled);
    static native void setLanInput(int word);
    static native int lanWord(int register);
    // Atomic snapshot readers/input only; all stream and producer operations
    // retain the class monitor. These three methods never access stream.
    static native boolean modBus(float[] values);
    static synchronized native int memoryFrames(int part);
    static synchronized native int deadlineMisses();
    static synchronized native int start(int device,int mode,int bursts,int format,int rate);
    static synchronized native int format();
    static synchronized native void reference(int mode);
    static synchronized native boolean referencePlaying();
    static synchronized native int bufferFrames();
    static synchronized native int burstFrames();
    static synchronized native int capacityFrames();
    static synchronized native int performanceMode();
    static synchronized native int resizeBuffer(int frames);
    static synchronized native int meanLoad();
    static synchronized native long callbackCount();
    static synchronized native int callbackTid();
    static synchronized native void setStereo(int a,int b,int c,int d,boolean mono);
    // duration count, load count, duration p95/p99 (us), load p95/p99 (permille).
    static synchronized native long[] callbackTiming();
    static synchronized native int[] engineVoices();
    static synchronized native void setScopeEnabled(boolean on);
    static synchronized native void stop();
    static synchronized native void flush();
    static synchronized native void resetTransport();
    static synchronized native void send(int status,int a,int b,long timestamp);
    static synchronized native int fault();
    static synchronized native int xruns();
    static synchronized native int device();
    static synchronized native int bpm();
    static synchronized native boolean running();
    static synchronized native int dropped();
    static synchronized native int bufferMicros();
}
