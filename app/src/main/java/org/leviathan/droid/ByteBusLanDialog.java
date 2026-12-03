package org.leviathan.droid;

import android.app.*;
import android.text.InputType;
import android.widget.*;
import java.io.IOException;

final class ByteBusLanDialog {
    private static EditText field(Activity host,LinearLayout box,String label,String text,boolean number){
        TextView title=new TextView(host);title.setText(label);box.addView(title);
        EditText e=new EditText(host);e.setSingleLine();e.setText(text);
        e.setInputType(number?InputType.TYPE_CLASS_NUMBER:InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);box.addView(e);return e;
    }
    static void show(Activity host,ByteBusLan lan){
        LinearLayout box=new LinearLayout(host);box.setOrientation(LinearLayout.VERTICAL);int p=(int)(16*host.getResources().getDisplayMetrics().density);box.setPadding(p,p,p,p);
        TextView status=new TextView(host);status.setText(lan.status()+"\nTrusted private LAN only. State transport, not remote clock.");box.addView(status);
        ByteBusLan.Fields f=lan.fields();
        EditText local=field(host,box,"Local IPv4:UDP port",f.local,false);
        EditText peer=field(host,box,"Peer / relay IPv4:UDP port",f.peer,false);
        EditText tx=field(host,box,"TX stream",Integer.toString(f.tx),true),rx=field(host,box,"RX stream",Integer.toString(f.rx),true);
        TextView title=new TextView(host);title.setText("Publish local register");box.addView(title);
        Spinner reg=new Spinner(host);reg.setAdapter(new ArrayAdapter<>(host,android.R.layout.simple_spinner_dropdown_item,new String[]{"Register 1","Register 2","Register 3","Register 4"}));reg.setSelection(lan.activeRegister());box.addView(reg);
        CheckBox internal=new CheckBox(host);internal.setText("Use RX instead of Register 4 in Droid coupling");internal.setChecked(lan.activeInternal());box.addView(internal);
        CheckBox venom=new CheckBox(host);venom.setText("Use RX instead of Register 4 in armed Venom coupling");venom.setChecked(lan.activeVenom());box.addView(venom);
        ScrollView scroll=new ScrollView(host);scroll.addView(box);
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle("ByteBus LAN v1").setView(scroll)
            .setPositiveButton("Start / replace",null).setNeutralButton("Stop",(d,w)->lan.stop()).setNegativeButton("Close",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{lan.start(local.getText().toString().trim(),peer.getText().toString().trim(),Integer.parseInt(tx.getText().toString().trim()),Integer.parseInt(rx.getText().toString().trim()),reg.getSelectedItemPosition(),internal.isChecked(),venom.isChecked());dialog.dismiss();}
            catch(IOException|RuntimeException e){status.setText("Cannot start: "+e.getMessage());}
        }));dialog.show();
    }
}
