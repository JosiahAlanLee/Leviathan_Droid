package org.leviathan.droid;

import android.app.*;
import android.content.res.ColorStateList;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.leviathan.venom.Parameters;

/** Optional, scrollable editor panel; hardware lives in SynthService. */
final class VenomPanelView extends LinearLayout {
    interface Files {void importSyx();void exportSyx();}
    private static final int BG=0xff121b1e,PANEL=0xff202d31,INK=0xffdce9e7,ACCENT=0xff8ed1b9;
    private final Activity host;
    private final VenomBridge bridge;
    private final Files files;
    private final float scale;
    private final Handler main=new Handler(Looper.getMainLooper());
    private TextView status,title;
    private Button arm,gate;
    private LinearLayout routeBox,paramBox;
    private final Button[] sourceButtons=new Button[4],targetButtons=new Button[4];
    private final SeekBar[] depth=new SeekBar[4],slew=new SeekBar[4];
    private final TextView[] depths=new TextView[4],slews=new TextView[4];
    private final boolean[] depthTouch=new boolean[4],slewTouch=new boolean[4];
    private final java.util.ArrayList<Control> controls=new java.util.ArrayList<>();
    private int section=1;
    private boolean update=false;
    private static final class Control{
        final Parameters.Param p;final TextView label;final SeekBar bar;final Button button;boolean touching;
        Control(Parameters.Param p,TextView l,SeekBar b,Button x){this.p=p;label=l;bar=b;button=x;}
    }
    VenomPanelView(Activity a,VenomBridge b,Files f,float scale){
        super(a);host=a;bridge=b;files=f;this.scale=scale;setOrientation(VERTICAL);setBackgroundColor(BG);setPadding(dp(8),dp(8),dp(8),dp(8));
        title=label("VENOM / HYBRID",19);addView(title);status=label("",12);addView(status);
        LinearLayout r=row(this);button(r,"To Venom",()->bridge.choose(host,true));button(r,"From Venom",()->bridge.choose(host,false));button(r,"Disconnect",bridge::disconnect);
        r=row(this);button(r,"Read Single",bridge::read);arm=button(r,"Writes locked",()->{
            if(bridge.snapshot().armed)bridge.arm(false);
            else confirm("Enable Venom live edits and coupling? Set monitor level low.",()->bridge.arm(true));
        });button(r,"Push Single",()->confirm("Replace the connected Venom Single edit buffer? No bank write.",bridge::push));
        r=row(this);button(r,"External input",this::external);gate=button(r,"Gate off",()->bridge.drone(!bridge.snapshot().drone));button(r,"Panic",bridge::panic);
        r=row(this);button(r,"MIDI channel",()->{String[] labels=new String[16];for(int i=0;i<16;i++)labels[i]="Channel "+(i+1);
            new AlertDialog.Builder(host).setTitle("Venom CC output channel").setItems(labels,(d,i)->bridge.channel(i)).show();});
        button(r,"Import .syx",files::importSyx);button(r,"Export .syx",files::exportSyx);
        addView(label("COUPLING / four routes • 25 Hz • depth 64 = zero",13));
        routeBox=new LinearLayout(host);routeBox.setOrientation(VERTICAL);addView(routeBox);
        for(int i=0;i<4;i++)buildRoute(i);
        addView(label("SINGLE PATCH / parameter changes sent on release",13));
        Spinner sections=new Spinner(host);sections.setAdapter(new ArrayAdapter<>(host,android.R.layout.simple_spinner_dropdown_item,Parameters.SECTIONS));addView(sections);sections.setSelection(section);
        paramBox=new LinearLayout(host);paramBox.setOrientation(VERTICAL);addView(paramBox);
        sections.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> a,View v,int pos,long id){section=pos;buildParams();refresh();}
            public void onNothingSelected(AdapterView<?> a){}
        });
        buildParams();refresh();
    }
    private int dp(float v){return Math.round(v*scale*getResources().getDisplayMetrics().density);}
    private TextView label(String s,float size){TextView t=new TextView(host);t.setText(s);t.setTextSize(size*scale);t.setTextColor(INK);return t;}
    private LinearLayout row(LinearLayout parent){LinearLayout r=new LinearLayout(host);r.setOrientation(HORIZONTAL);parent.addView(r,new LayoutParams(-1,-2));return r;}
    private Button button(LinearLayout row,String s,Runnable action){
        Button b=new Button(host);b.setText(s);b.setTextSize(11*scale);b.setAllCaps(false);b.setTextColor(INK);b.setBackgroundTintList(ColorStateList.valueOf(0xff34494b));b.setOnClickListener(v->action.run());
        row.addView(b,new LayoutParams(0,-2,1));return b;
    }
    private LinearLayout card(LinearLayout parent){
        LinearLayout c=new LinearLayout(host);c.setOrientation(VERTICAL);c.setBackgroundColor(PANEL);c.setPadding(dp(6),dp(4),dp(6),dp(4));LayoutParams p=new LayoutParams(-1,-2);p.bottomMargin=dp(4);parent.addView(c,p);return c;
    }
    private void confirm(String s,Runnable action){new AlertDialog.Builder(host).setMessage(s).setPositiveButton("Confirm",(d,w)->action.run()).setNegativeButton("Cancel",null).show();}
    private void external(){
        String[] items={"Analog L/R + oscillators","Analog L/R only","USB L/R + oscillators","USB L/R only"};
        new AlertDialog.Builder(host).setTitle("External audio to filter").setItems(items,(d,i)->confirm("Set external input to level 64? USB dry monitor is not changed.",()->bridge.external(i>=2,(i&1)==1))).show();
    }
    private SeekBar bar(LinearLayout parent,int max){
        SeekBar b=new SeekBar(host);b.setMax(max);ColorStateList tint=ColorStateList.valueOf(ACCENT);b.setProgressTintList(tint);b.setThumbTintList(tint);parent.addView(b);return b;
    }
    private void buildRoute(int i){
        LinearLayout c=card(routeBox);addRouteHeader(c,i);LinearLayout r=row(c);
        sourceButtons[i]=button(r,"Off",()->new AlertDialog.Builder(host).setTitle("Source").setItems(VenomBridge.SOURCES,(d,k)->{int[] x=bridge.snapshot().routes[i];bridge.route(i,k,x[1],x[2],x[3]);}).show());
        targetButtons[i]=button(r,"Cutoff",()->new AlertDialog.Builder(host).setTitle("Destination").setItems(VenomBridge.TARGETS,(d,k)->{int[] x=bridge.snapshot().routes[i];bridge.route(i,x[0],k,x[2],x[3]);}).show());
        depths[i]=label("",12);c.addView(depths[i]);depth[i]=bar(c,127);
        slews[i]=label("",12);c.addView(slews[i]);slew[i]=bar(c,127);
        for(int k=0;k<2;k++){
            final boolean isDepth=k==0;SeekBar b=isDepth?depth[i]:slew[i];
            b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar bar,int value,boolean user){if(user)(isDepth?depths[i]:slews[i]).setText((isDepth?"Depth ":"Slew ")+value);}
                public void onStartTrackingTouch(SeekBar bar){if(isDepth)depthTouch[i]=true;else slewTouch[i]=true;}
                public void onStopTrackingTouch(SeekBar bar){if(isDepth)depthTouch[i]=false;else slewTouch[i]=false;int[] x=bridge.snapshot().routes[i];bridge.route(i,x[0],x[1],isDepth?bar.getProgress():x[2],isDepth?x[3]:bar.getProgress());}
            });
        }
    }
    private void addRouteHeader(LinearLayout c,int i){
        LinearLayout r=row(c);TextView t=label("Route "+(i+1),13);r.addView(t,new LayoutParams(0,-2,1));
        button(r,"Zero",()->{int[] x=bridge.snapshot().routes[i];bridge.route(i,x[0],x[1],64,x[3]);});
    }
    private void buildParams(){
        if(paramBox==null)return;paramBox.removeAllViews();controls.clear();
        for(Parameters.Param p:Parameters.section(section)){
            LinearLayout c=card(paramBox);TextView l=label(p.label,12);c.addView(l);
            if(p.options!=null){
                Button b=button(row(c),"—",()->new AlertDialog.Builder(host).setTitle(p.label).setItems(p.options,(d,k)->bridge.edit(p,k+p.min)).show());
                controls.add(new Control(p,l,null,b));
            }else{
                SeekBar b=bar(c,p.max-p.min);Control ctrl=new Control(p,l,b,null);controls.add(ctrl);
                b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                    public void onProgressChanged(SeekBar bar,int value,boolean user){if(user)l.setText(p.label+" · "+Parameters.safeValue(p,value+p.min));}
                    public void onStartTrackingTouch(SeekBar bar){ctrl.touching=true;}
                    public void onStopTrackingTouch(SeekBar bar){ctrl.touching=false;bridge.edit(p,Parameters.safeValue(p,bar.getProgress()+p.min));}
                });
            }
        }
    }
    private final Runnable poll=new Runnable(){public void run(){refresh();main.postDelayed(this,200);}};
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();main.removeCallbacks(poll);main.post(poll);}
    @Override protected void onDetachedFromWindow(){main.removeCallbacks(poll);super.onDetachedFromWindow();}
    private void refresh(){
        VenomBridge.Snapshot s=bridge.snapshot();
        title.setText("VENOM / "+(s.patch==null?"No patch":org.leviathan.venom.Protocol.name(s.patch))+(s.verified?" · READ":" · LOCAL"));
        status.setText(s.status+" | Ch "+(s.channel+1));arm.setText(s.armed?"Writes armed":"Writes locked");gate.setText(s.drone?"Gate on":"Gate off");
        for(int i=0;i<4;i++){int[] x=s.routes[i];sourceButtons[i].setText(VenomBridge.SOURCES[x[0]]);targetButtons[i].setText(VenomBridge.TARGETS[x[1]]);
            if(!depthTouch[i]){depth[i].setProgress(x[2]);depths[i].setText("Depth "+(x[2]-64));}
            if(!slewTouch[i]){slew[i].setProgress(x[3]);slews[i].setText("Slew "+x[3]);}
        }
        for(Control c:controls){
            boolean has=s.patch!=null;
            if(c.button!=null)c.button.setEnabled(has);
            if(c.bar!=null)c.bar.setEnabled(has);
            if(!has||c.touching)continue;
            int raw=c.p.get(s.patch);
            c.label.setText(c.p.label+" · "+raw);
            if(c.bar!=null)c.bar.setProgress(Math.max(0,Math.min(c.bar.getMax(),raw-c.p.min)));
            else c.button.setText(raw>=c.p.min&&raw-c.p.min<c.p.options.length?c.p.options[raw-c.p.min]:"Raw "+raw);
        }
    }
}
