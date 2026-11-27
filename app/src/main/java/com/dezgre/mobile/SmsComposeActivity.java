package com.dezgre.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.telephony.SmsManager;
import android.widget.Toast;

/** An external SENDTO intent must never send a chargeable SMS without a visible user action. */
public final class SmsComposeActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent intent=getIntent();
        Uri data=intent==null?null:intent.getData();
        if(intent==null||!Intent.ACTION_SENDTO.equals(intent.getAction())||data==null||
                !("sms".equalsIgnoreCase(data.getScheme())||"smsto".equalsIgnoreCase(data.getScheme()))){
            finish();return;
        }
        String destination=data.getSchemeSpecificPart();
        if(destination==null){finish();return;}
        int query=destination.indexOf('?');
        if(query>=0)destination=destination.substring(0,query);
        final String phone=destination.trim().replaceAll("[\\s().-]","");
        String body=intent.getStringExtra("sms_body");
        if(body==null){
            CharSequence extra=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
            body=extra==null?"":extra.toString();
        }
        final String message=body;
        if(!phone.matches("\\+?[0-9]{6,20}")||message.trim().isEmpty()||message.length()>5000||
                !SmsGatewayRuntime.hasSendPermission(this)){finish();return;}
        new AlertDialog.Builder(this)
                .setTitle("Confirmar envío de SMS")
                .setMessage("Destinatario: "+phone+"\n\n"+message+"\n\nTu operador puede cobrar por este SMS.")
                .setNegativeButton("Cancelar",(d,w)->finish())
                .setPositiveButton("Enviar",(d,w)->{
                    if(SmsGatewayRuntime.hasSendPermission(this))try{
                        SmsManager manager=SmsManager.getDefault();
                        java.util.ArrayList<String> parts=manager.divideMessage(message);
                        if(parts.size()==1)manager.sendTextMessage(phone,null,message,null,null);
                        else manager.sendMultipartTextMessage(phone,null,parts,null,null);
                        Toast.makeText(this,"SMS solicitado",Toast.LENGTH_SHORT).show();
                    }catch(Exception ignored){Toast.makeText(this,"No se pudo enviar el SMS",Toast.LENGTH_SHORT).show();}
                    finish();
                }).setOnCancelListener(d->finish()).show();
    }
}
