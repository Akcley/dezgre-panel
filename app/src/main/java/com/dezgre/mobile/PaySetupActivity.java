package com.dezgre.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;
import android.view.ViewGroup;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import org.json.JSONObject;

/** The owner must authorize the exact assigned business account on this installation.
 * Android's global listener permission alone never enables capture. */
public final class PaySetupActivity extends Activity {
    private static final ExecutorService offerExecutor=Executors.newSingleThreadExecutor();
    private static volatile long lastOffer=0;
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private PayCapture.Account pending;
    private String pendingHash="",pendingScope="";
    private boolean awaitingPermission=false,busy=false;

    static void offer(Activity activity){
        long now=android.os.SystemClock.elapsedRealtime();
        synchronized(PaySetupActivity.class){if(lastOffer!=0&&now-lastOffer<60000)return;lastOffer=now;}
        offerExecutor.execute(()->{
            try{
                String bearer=PayCapture.bearer(activity),scope=PayCapture.scope(bearer);
                if(scope.isEmpty())return;
                JSONObject j=PayCapture.hello(bearer);
                boolean needed=false;
                for(PayCapture.Account a:PayCapture.accounts(j))
                    if(!a.consented||!PayCapture.hasPermission(activity)||PayCapture.receiverHash(activity,scope,a).isEmpty()){needed=true;break;}
                if(!needed)return;
                activity.runOnUiThread(()->{
                    if(!activity.isFinishing()&&!activity.isDestroyed()&&activity.hasWindowFocus()&&scope.equals(PayCapture.scope(PayCapture.bearer(activity))))
                        activity.startActivity(new Intent(activity,PaySetupActivity.class));
                });
            }catch(Exception ignored){}
        });
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(20*getResources().getDisplayMetrics().density);content.setPadding(p,p,p,p);
        scroll.addView(content);setContentView(scroll);
        load();
    }
    private void line(String value){
        TextView text=new TextView(this);text.setText(value);text.setTextSize(16);
        text.setPadding(0,12,0,12);content.addView(text);
    }
    private void button(String label,Runnable callback){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setOnClickListener(v->callback.run());
        content.addView(b,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
    }
    private void load(){
        if(busy)return;busy=true;content.removeAllViews();line("DEZGRE PAY · Cuentas autorizadas");line("Consultando configuración…");
        executor.execute(()->{
            try{
                String token=PayCapture.bearer(this),scope=PayCapture.scope(token);
                JSONObject result=PayCapture.hello(token);
                List<PayCapture.Account> accounts=PayCapture.accounts(result);
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    busy=false;content.removeAllViews();line("DEZGRE PAY");
                    line("Solo pagos entrantes de cuentas empresariales autorizadas. No se comparten notificaciones completas, contraseñas, códigos, saldos ni mensajes personales.");
                    if(!result.optBoolean("captureEnabled"))line("La recepción aún está desactivada en el servidor.");
                    if(accounts.isEmpty())line("No hay cuentas con detector validado para este dispositivo.");
                    for(PayCapture.Account a:accounts){
                        boolean active=a.consented&&a.enabled&&!PayCapture.receiverHash(this,scope,a).isEmpty()&&PayCapture.hasPermission(this);
                        line(a.provider+" · "+a.label+(active?" · Autorizada":" · Pendiente"));
                        button(active?"Revisar autorización":"Autorizar cuenta",()->ask(a,scope));
                        if(a.consented||!PayCapture.receiverHash(this,scope,a).isEmpty())
                            button("Desactivar "+a.label,()->disable(a,scope));
                    }
                    button("Cerrar",this::finish);
                });
            }catch(Exception e){runOnUiThread(()->{busy=false;if(!isFinishing()){content.removeAllViews();line("No se pudo consultar DEZGRE PAY. Revisa la sesión y la conexión.");button("Reintentar",this::load);button("Cerrar",this::finish);}});}
        });
    }
    private void ask(PayCapture.Account a,String scope){
        if(busy)return;
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(24,12,24,12);
        TextView disclosure=new TextView(this);
        disclosure.setText(a.version==2?"Autoriza únicamente si Yape en este celular recibe pagos exclusivamente de la empresa. Si también recibe pagos personales, no lo habilites. DEZGRE PAY transmite importe, fecha y remitente ya enmascarado si está disponible. Descarta el código de seguridad y no envía textos completos. Puedes revocar el acceso en Android o el CRM.":"Android concede acceso a notificaciones a DEZGRE. La función solo examinará avisos nuevos de "+a.provider+" ("+a.pkg+") que coincidan con el receptor empresarial autorizado. Solo enviará importe, fecha e identificador de cuenta a DEZGRE PAY. No habilites una cuenta mixta o personal. Puedes revocar el acceso en Android o en el CRM.");
        box.addView(disclosure);
        EditText receiver=new EditText(this);receiver.setSingleLine(true);receiver.setHint("Receptor exacto después de: "+a.receiver);if(a.version==1)box.addView(receiver);
        CheckBox check=new CheckBox(this);check.setText(a.version==2?"Confirmo que esta aplicación Yape recibe exclusivamente pagos empresariales y autorizo la lectura de esos avisos.":"Confirmo que esta cuenta es exclusivamente empresarial, que el receptor corresponde a la empresa y autorizo esta lectura.");box.addView(check);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Autorizar "+a.label).setView(box)
            .setNegativeButton("Cancelar",null).setPositiveButton("Continuar",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=PayNoticeParser.normalize(receiver.getText().toString());
            if(!check.isChecked()||(a.version==1&&(value.length()<4||value.length()>100||value.matches("[0-9 .-]+")))){
                Toast.makeText(this,"Confirma la cuenta empresarial y escribe el receptor identificable.",Toast.LENGTH_LONG).show();return;
            }
            if(!scope.equals(PayCapture.scope(PayCapture.bearer(this)))){dialog.dismiss();load();return;}
            pending=a;pendingScope=scope;pendingHash=NotificationSoundCache.hash(a.version==2?"EXCLUSIVE_BUSINESS_APP_V2":value);dialog.dismiss();
            if(PayCapture.hasPermission(this))completeConsent();
            else{
                awaitingPermission=true;
                try{
                    openSystemNotificationAccess();
                }catch(android.content.ActivityNotFoundException | SecurityException ignored){
                    awaitingPermission=false;pending=null;pendingHash="";pendingScope="";
                    Toast.makeText(this,"El dispositivo no permite abrir el acceso a notificaciones.",Toast.LENGTH_LONG).show();
                }
            }
        }));
        dialog.show();
    }
    private void openSystemNotificationAccess(){
        if(android.os.Build.VERSION.SDK_INT>=30){
            Intent detail=new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS);
            detail.putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    new android.content.ComponentName(this,PayNotificationListener.class).flattenToString());
            try{startActivity(detail);return;}
            catch(android.content.ActivityNotFoundException | SecurityException ignored){}
        }
        startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    }
    @Override protected void onResume(){
        super.onResume();
        if(awaitingPermission){
            awaitingPermission=false;
            if(PayCapture.hasPermission(this))completeConsent();
            else{pending=null;pendingHash="";Toast.makeText(this,"Acceso no concedido. No se activó la captura.",Toast.LENGTH_LONG).show();}
        }
    }
    private void completeConsent(){
        PayCapture.Account a=pending;String hash=pendingHash,scope=pendingScope;
        pending=null;pendingHash="";pendingScope="";
        if(a==null||busy||!PayCapture.hasPermission(this))return;
        busy=true;
        executor.execute(()->{
            boolean ok=false;
            try{
                String token=PayCapture.bearer(this);
                if(scope.equals(PayCapture.scope(token))&&PayCapture.hasPermission(this)){
                    JSONObject config=PayCapture.request(token,null);
                    boolean valid=false;
                    for(PayCapture.Account fresh:PayCapture.accounts(config))
                        if(fresh.id.equals(a.id)&&fresh.signature.equals(a.signature)){valid=true;break;}
                    if(valid&&PayCapture.hasPermission(this)&&scope.equals(PayCapture.scope(PayCapture.bearer(this)))&&PayCapture.consent(token,a,true))
                        ok=PayCapture.approve(this,scope,a,hash);
                }
            }catch(Exception ignored){}
            boolean success=ok;
            runOnUiThread(()->{busy=false;if(!isFinishing()){Toast.makeText(this,success?"Cuenta autorizada":"No se activó la captura",Toast.LENGTH_LONG).show();load();}});
        });
    }
    private void disable(PayCapture.Account a,String scope){
        if(busy)return;
        PayCapture.revoke(this,scope,a);busy=true;
        executor.execute(()->{
            try{String token=PayCapture.bearer(this);if(scope.equals(PayCapture.scope(token)))PayCapture.consent(token,a,false);}catch(Exception ignored){}
            runOnUiThread(()->{busy=false;if(!isFinishing())load();});
        });
    }
    @Override protected void onDestroy(){executor.shutdown();super.onDestroy();}
}
