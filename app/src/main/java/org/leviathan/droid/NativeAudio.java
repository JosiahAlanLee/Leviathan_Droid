package org.leviathan.droid;
final class NativeAudio {
    static { System.loadLibrary("leviathan"); }
    static synchronized native boolean setUserFrames(short[] frames);
    static synchronized native boolean setModel(float[] model);
    static synchronized native int peakLoad();
    static synchronized native float[] scope();
    static synchronized native int memoryFrames(int part);
    static synchronized native int deadlineMisses();
    static synchronized native int start(int device);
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
