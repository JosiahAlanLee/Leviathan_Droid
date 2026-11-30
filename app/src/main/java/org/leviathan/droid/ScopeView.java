package org.leviathan.droid;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Display-only, decimated pre-pan part signal. Not a calibrated oscilloscope. */
final class ScopeView extends View {
    private final float[] samples=new float[128];
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final int color;
    ScopeView(Context context,int color){
        super(context);this.color=color;
        setContentDescription("Live part audio waveform, decimated");
    }
    void update(float[] source,int part){
        if(source==null||source.length!=512)return;
        System.arraycopy(source,part*128,samples,0,128);invalidate();
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);float w=getWidth(),h=getHeight(),mid=h/2;
        canvas.drawColor(Color.rgb(12,20,23));
        paint.setColor(Color.rgb(38,58,61));paint.setStrokeWidth(1);
        for(int i=1;i<4;i++)canvas.drawLine(w*i/4,0,w*i/4,h,paint);
        canvas.drawLine(0,mid,w,mid,paint);
        path.reset();
        for(int i=0;i<128;i++){
            float x=i*w/127,y=mid-Math.max(-1,Math.min(1,samples[i]))*mid*.9f;
            if(i==0)path.moveTo(x,y);else path.lineTo(x,y);
        }
        paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.7f);
        canvas.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);
    }
}
