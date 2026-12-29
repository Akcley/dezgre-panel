package com.dezgre.mobile;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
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
    private static volatile String lastPendingOffer="";
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private static final int INK=0xff0a0a0a, BG=0xfff4f4f5, SURFACE=0xffffffff, TEXT=0xff0a0a0a, MUTED=0xff62626b, BORDER=0xffe4e4e7, SOFT=0xfff1f1f3;
    private PayCapture.Account pending;
    private String pendingHash="",pendingScope="";
    private boolean awaitingPermission=false,busy=false;

    static void offer(Activity activity){offer(activity,false);}
    static void offer(Activity activity,boolean urgent){
        long now=android.os.SystemClock.elapsedRealtime();
        synchronized(PaySetupActivity.class){if(lastOffer!=0&&now-lastOffer<(urgent?5000:60000))return;lastOffer=now;}
        offerExecutor.execute(()->{
            try{
                String bearer=PayCapture.bearer(activity),scope=PayCapture.scope(bearer);
                if(scope.isEmpty())return;
                JSONObject j=PayCapture.hello(activity,bearer);
                StringBuilder pendingAccounts=new StringBuilder(scope);
                boolean needed=false;
                for(PayCapture.Account a:PayCapture.accounts(j))
                    if(!a.consented||!PayCapture.hasPermission(activity)||PayCapture.receiverHash(activity,scope,a).isEmpty()){needed=true;pendingAccounts.append(a.id).append(a.signature);}
                if(!needed){lastPendingOffer="";return;}
                String fingerprint=NotificationSoundCache.hash(pendingAccounts.toString());
                if(fingerprint.equals(lastPendingOffer))return;
                activity.runOnUiThread(()->{
                    if(!activity.isFinishing()&&!activity.isDestroyed()&&activity.hasWindowFocus()&&scope.equals(PayCapture.scope(PayCapture.bearer(activity))))
                        {lastPendingOffer=fingerprint;activity.startActivity(new Intent(activity,PaySetupActivity.class));}
                });
            }catch(Exception ignored){}
        });
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(INK);
        getWindow().setNavigationBarColor(BG);
        if(android.os.Build.VERSION.SDK_INT>=26)getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(20),dp(24),dp(20),dp(24));
        scroll.addView(content);setContentView(scroll);load();
    }
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int color,int stroke,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));
        if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));t.setLineSpacing(dp(2),1f);return t;
    }
    private void gap(LinearLayout parent,int h){parent.addView(new Space(this),new LinearLayout.LayoutParams(1,dp(h)));}
    private void line(String value){content.addView(text(value,14,MUTED,false));gap(content,12);}
    private LinearLayout card(LinearLayout parent){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(16),dp(16),dp(16),dp(16));
        box.setBackground(shape(SURFACE,BORDER,18));
        parent.addView(box,new LinearLayout.LayoutParams(-1,-2));gap(parent,12);return box;
    }
    private void header(){
        TextView brand=text("DEZGRE  /  PAY",12,INK,true);brand.setLetterSpacing(.08f);content.addView(brand);gap(content,8);
        content.addView(text("Cuentas de pago",26,TEXT,true));gap(content,8);
        line("Administra la recepción de pagos empresariales en este dispositivo.");
    }
    private Button action(String label,boolean primary,Runnable callback){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(14);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        b.setTextColor(primary?Color.WHITE:INK);b.setBackground(new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(0x22000000),shape(primary?INK:SURFACE,primary?INK:BORDER,12),null));
        b.setStateListAnimator(null);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setPadding(dp(12),dp(8),dp(12),dp(8));
        b.setOnClickListener(v->callback.run());return b;
    }
    private void button(LinearLayout parent,String label,boolean primary,Runnable callback){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(10);parent.addView(action(label,primary,callback),p);
    }
    private void button(String label,Runnable callback){button(content,label,!"Cerrar".equals(label),callback);}
    private void accountCard(PayCapture.Account a,String scope,boolean active){
        LinearLayout box=card(content);
        box.addView(text(a.providerName,12,INK,true));gap(box,5);box.addView(text(a.label,19,TEXT,true));gap(box,8);
        TextView status=text(active?"Autorizada":"Pendiente de autorización",12,active?INK:0xff795b24,true);
        status.setPadding(dp(10),dp(5),dp(10),dp(5));status.setBackground(shape(active?SOFT:0xfffff5e2,0,20));
        box.addView(status,new LinearLayout.LayoutParams(-2,-2));gap(box,6);
        button(box,active?"Revisar autorización":"Autorizar cuenta",true,()->ask(a,scope));
        if(a.consented||!PayCapture.receiverHash(this,scope,a).isEmpty())button(box,"Desactivar cuenta",false,()->disable(a,scope));
    }
    private void statusRow(LinearLayout box,String name,String value,boolean ok){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(name,13,MUTED,false),new LinearLayout.LayoutParams(0,-2,1));
        row.addView(text(value,13,ok?TEXT:0xffc62f35,true));
        gap(box,10);box.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    private boolean batteryFree(){
        android.os.PowerManager power=(android.os.PowerManager)getSystemService(POWER_SERVICE);
        return power!=null&&power.isIgnoringBatteryOptimizations(getPackageName());
    }
    private void statusCard(){
        boolean permission=PayCapture.hasPermission(this),alive=PayNotificationListener.alive(),battery=batteryFree();
        long last=PayNotificationListener.lastDetected(this);
        LinearLayout box=card(content);box.addView(text("Estado de la captura",15,TEXT,true));
        statusRow(box,"Acceso a notificaciones",permission?"Permitido":"Sin permiso",permission);
        statusRow(box,"Lector",alive?"Conectado":"Apagado",alive);
        statusRow(box,"Batería",battery?"Sin restricciones":"Restringida",battery);
        statusRow(box,"Último pago detectado",last==0?"Ninguno todavía":new java.text.SimpleDateFormat("dd/MM HH:mm",java.util.Locale.US).format(new java.util.Date(last)),true);
        if(permission)button(box,"Reconectar",true,()->{
            PayNotificationListener.forceRebind(this,true);
            Toast.makeText(this,"Reconectando el lector…",Toast.LENGTH_SHORT).show();
            content.postDelayed(()->{PayNotificationListener.requestRefresh(this);load();},3500);
        });
        if(!battery)button(box,"Permitir en segundo plano",false,this::openBatterySettings);
    }
    private void openBatterySettings(){
        try{startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,android.net.Uri.parse("package:"+getPackageName())));}
        catch(Exception first){try{startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}catch(Exception ignored){}}
    }
    private void load(){
        if(busy)return;busy=true;content.removeAllViews();header();line("Consultando configuración…");
        executor.execute(()->{
            try{
                String token=PayCapture.bearer(this),scope=PayCapture.scope(token);
                JSONObject result=PayCapture.hello(this,token);
                List<PayCapture.Account> accounts=PayCapture.accounts(result);
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    busy=false;content.removeAllViews();header();
                    LinearLayout info=card(content);info.addView(text("Privacidad y seguridad",15,INK,true));gap(info,6);
                    info.addView(text("Solo pagos entrantes de cuentas empresariales autorizadas. Se comparte el importe, la fecha, el remitente enmascarado y, para Yape, el código de 3 dígitos del comprobante. No se comparten claves, códigos de inicio de sesión, saldos ni mensajes personales.",13,MUTED,false));
                    if(!result.optBoolean("captureEnabled"))line("La recepción aún está desactivada en el servidor.");
                    if(accounts.isEmpty())line("No hay cuentas con detector validado para este dispositivo.");
                    statusCard();
                    for(PayCapture.Account a:accounts){
                        boolean active=a.consented&&a.enabled&&!PayCapture.receiverHash(this,scope,a).isEmpty()&&PayCapture.hasPermission(this);
                        accountCard(a,scope,active);
                    }
                    button("Actualizar",()->{PayNotificationListener.requestRefresh(this);load();});
                    button("Cerrar",this::finish);
                });
            }catch(Exception e){runOnUiThread(()->{busy=false;if(!isFinishing()){content.removeAllViews();line("No se pudo consultar DEZGRE PAY. Revisa la sesión y la conexión.");button("Reintentar",this::load);button("Cerrar",this::finish);}});}
        });
    }
    private void ask(PayCapture.Account a,String scope){
        if(busy)return;
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(20),dp(20),dp(20),dp(20));box.setBackground(shape(SURFACE,BORDER,22));
        box.addView(text("DEZGRE PAY",12,INK,true));gap(box,8);box.addView(text("Autorizar "+a.label,22,TEXT,true));gap(box,12);
        TextView disclosure=text("",14,MUTED,false);
        disclosure.setText(a.version==2?"Autoriza únicamente si Yape en este celular recibe pagos exclusivamente de la empresa. Si también recibe pagos personales, no lo habilites. DEZGRE PAY transmite importe, fecha, remitente ya enmascarado y el código de verificación de 3 dígitos del comprobante de pago, si están disponibles. No transmite códigos de inicio de sesión, claves ni textos completos. Puedes revocar el acceso en Android o el CRM.":"Android concede acceso a notificaciones a DEZGRE. La función solo examinará avisos nuevos de "+a.provider+" ("+a.pkg+") que coincidan con el receptor empresarial autorizado. Solo enviará importe, fecha e identificador de cuenta a DEZGRE PAY. No habilites una cuenta mixta o personal. Puedes revocar el acceso en Android o en el CRM.");
        if(a.version==3)disclosure.setText("Autoriza únicamente avisos empresariales de "+a.providerName+". "+(a.receiverRequired()?"Se exige coincidencia exacta con el receptor empresarial. ":"La aplicación debe recibir exclusivamente pagos de la empresa. ")+"Se transmite importe, fecha y remitente enmascarado si la regla lo permite. "+(a.rule.receiptAllowed()?"También el código de tres dígitos del comprobante, si existe. ":"")+"No se transmiten claves, códigos de autenticación, saldos ni textos completos. Puedes revocar el acceso.");
        box.addView(disclosure);gap(box,12);
        EditText receiver=new EditText(this);receiver.setSingleLine(true);receiver.setTextSize(14);receiver.setTextColor(TEXT);receiver.setHintTextColor(MUTED);receiver.setPadding(dp(12),dp(10),dp(12),dp(10));receiver.setBackground(shape(BG,BORDER,12));receiver.setHint("Receptor exacto después de: "+a.receiver);if(a.receiverRequired()){if(a.version==3)receiver.setHint("Receptor empresarial exacto");box.addView(receiver);gap(box,10);}
        CheckBox check=new CheckBox(this);check.setTextColor(TEXT);check.setTextSize(14);check.setButtonTintList(ColorStateList.valueOf(INK));check.setPadding(dp(4),dp(8),dp(4),dp(8));check.setBackground(shape(SOFT,0,12));check.setText(a.version==2?"Confirmo que esta aplicación Yape recibe exclusivamente pagos empresariales y autorizo la lectura de esos avisos.":"Confirmo que esta cuenta es exclusivamente empresarial, que el receptor corresponde a la empresa y autorizo esta lectura.");if(a.version==3)check.setText(a.receiverRequired()?"Confirmo el receptor empresarial exacto y autorizo estos avisos.":"Confirmo que esta aplicación recibe exclusivamente pagos empresariales y autorizo estos avisos.");box.addView(check);
        Dialog dialog=new Dialog(this);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView modalScroll=new ScrollView(this);modalScroll.setFillViewport(false);modalScroll.addView(box);dialog.setContentView(modalScroll);
        button(box,"Continuar",true,()->{
            String value=PayNoticeParser.normalize(receiver.getText().toString());
            if(!check.isChecked()||(a.receiverRequired()&&(value.length()<4||value.length()>100||value.matches("[0-9 .-]+")))){
                Toast.makeText(this,"Confirma la cuenta empresarial y escribe el receptor identificable.",Toast.LENGTH_LONG).show();return;
            }
            if(!scope.equals(PayCapture.scope(PayCapture.bearer(this)))){dialog.dismiss();load();return;}
            pending=a;pendingScope=scope;pendingHash=NotificationSoundCache.hash(a.receiverRequired()?value:a.version==3?"EXCLUSIVE_BUSINESS_APP_V3":"EXCLUSIVE_BUSINESS_APP_V2");dialog.dismiss();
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
        });
        button(box,"Cancelar",false,dialog::dismiss);
        dialog.show();
        if(dialog.getWindow()!=null){dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);int width=Math.min(getResources().getDisplayMetrics().widthPixels-dp(32),dp(440));dialog.getWindow().setLayout(width,-2);}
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
    private boolean resumed=false;
    @Override protected void onResume(){
        super.onResume();
        if(resumed&&!awaitingPermission)load(); // Refresh the status after returning from Android settings.
        resumed=true;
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
                    JSONObject config=PayCapture.request(this,token,null);
                    boolean valid=false;
                    for(PayCapture.Account fresh:PayCapture.accounts(config))
                        if(fresh.id.equals(a.id)&&fresh.signature.equals(a.signature)){valid=true;break;}
                    if(valid&&PayCapture.hasPermission(this)&&scope.equals(PayCapture.scope(PayCapture.bearer(this)))&&PayCapture.consent(this,token,a,true))
                        ok=PayCapture.approve(this,scope,a,hash);
                }
            }catch(Exception ignored){}
            boolean success=ok;
            runOnUiThread(()->{busy=false;if(!isFinishing()){PayNotificationListener.requestRefresh(this);Toast.makeText(this,success?"Cuenta autorizada":"No se activó la captura",Toast.LENGTH_LONG).show();load();}});
        });
    }
    private void disable(PayCapture.Account a,String scope){
        if(busy)return;
        PayCapture.revoke(this,scope,a);PayNotificationListener.requestRefresh(this);busy=true;
        executor.execute(()->{
            try{String token=PayCapture.bearer(this);if(scope.equals(PayCapture.scope(token)))PayCapture.consent(this,token,a,false);}catch(Exception ignored){}
            runOnUiThread(()->{busy=false;if(!isFinishing())load();});
        });
    }
    @Override protected void onDestroy(){executor.shutdown();super.onDestroy();}
}
