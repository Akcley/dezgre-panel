package com.dezgre.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.ArrayList;

/** One-time, optional permission onboarding. No payment account or SMS gateway is enabled here. */
public final class StartupPermissionsActivity extends Activity {
    private static final String PREFS="dezgre_permissions_onboarding";
    private static final String DONE="reviewed_v1";
    static final int REQUEST=7410;
    private static final int BASIC=7411,CAMERA=7412,SMS=7413;
    private static final int GREEN=Color.rgb(6,64,43);
    private static final String[] SMS_PERMISSIONS={Manifest.permission.SEND_SMS,Manifest.permission.RECEIVE_SMS,Manifest.permission.READ_SMS};
    private LinearLayout root;
    private boolean basicSequence=false;
    private boolean pending=false;
    private boolean initialBasicStarted=false;

    static boolean reviewed(Context c){return c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getBoolean(DONE,false);}
    private void complete(){
        getSharedPreferences(PREFS,MODE_PRIVATE).edit().putBoolean(DONE,true).commit();
        setResult(RESULT_OK);finish();
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(state!=null){basicSequence=state.getBoolean("basicSequence");pending=state.getBoolean("pending");initialBasicStarted=state.getBoolean("initialBasicStarted");}
        getWindow().setStatusBarColor(Color.WHITE);
        getWindow().setNavigationBarColor(Color.WHITE);
        int flags=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if(Build.VERSION.SDK_INT>=26)flags|=View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(flags);
        render();
    }
    @Override protected void onSaveInstanceState(Bundle b){
        b.putBoolean("basicSequence",basicSequence);b.putBoolean("pending",pending);b.putBoolean("initialBasicStarted",initialBasicStarted);super.onSaveInstanceState(b);
    }
    @Override protected void onResume(){super.onResume();if(!pending)render();}
    @Override protected void onPostResume(){
        super.onPostResume();
        if(!initialBasicStarted&&!pending&&!reviewed(this)){
            initialBasicStarted=true;
            // Standard Android dialogs for the two ordinary permissions, once on first entry.
            root.post(()->{
                if(isFinishing()||isDestroyed()||pending)return;
                basicSequence=true;
                requestPush();
            });
        }
    }
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int color,int stroke){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(14));d.setStroke(dp(1),stroke);return d;
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private void gap(LinearLayout parent,int size){Space s=new Space(this);parent.addView(s,new LinearLayout.LayoutParams(1,dp(size)));}
    private void button(LinearLayout parent,String label,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(14);
        b.setTextColor(primary?Color.WHITE:GREEN);b.setBackground(bg(primary?GREEN:Color.WHITE,primary?GREEN:0xffd9e4df));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(48));
        p.topMargin=dp(9);parent.addView(b,p);b.setEnabled(!pending);b.setOnClickListener(v->action.run());
    }
    private boolean granted(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    private boolean smsGranted(){for(String p:SMS_PERMISSIONS)if(!granted(p))return false;return true;}
    private boolean hasCamera(){return getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY);}
    private boolean hasSms(){return getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY);}
    private void card(String name,String desc,boolean granted,String action,Runnable run){
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(14),dp(12),dp(14),dp(12));
        card.setBackground(bg(Color.WHITE,0xffe0e7e3));
        card.addView(text(name,16,0xff162b22,true));gap(card,5);
        card.addView(text(granted?"Permitido":"Pendiente · opcional",12,granted?GREEN:0xff7a6550,true));gap(card,5);
        card.addView(text(desc,14,0xff54635c,false));
        if(!granted)button(card,action,false,run);
        else button(card,"Revisar acceso",false,run);
        root.addView(card,new LinearLayout.LayoutParams(-1,-2));gap(root,10);
    }
    private void render(){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(0xfff6f8f7);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(20),dp(24),dp(20),dp(24));scroll.addView(root);
        root.addView(text("DEZGRE",16,GREEN,true));gap(root,6);
        root.addView(text("Configura tus permisos",25,0xff162b22,true));gap(root,8);
        root.addView(text("Elige los accesos que necesitas. Android te pedirá aceptar o rechazar cada permiso. Puedes continuar sin autorizarlos.",14,0xff54635c,false));gap(root,12);
        button(root,"Configurar avisos y cámara",true,()->{if(!pending){basicSequence=true;requestPush();}});
        gap(root,14);
        card("Notificaciones de DEZGRE","Recibe pedidos, ventas, soporte y avisos de pagos con los sonidos configurados.",DezgreNotificationManager.hasPermission(this),"Permitir notificaciones",()->{basicSequence=false;if(DezgreNotificationManager.hasPermission(this))openAppSettings();else requestPush();});
        if(hasCamera())card("Cámara","Escanea códigos QR y utiliza las funciones que requieren cámara.",granted(Manifest.permission.CAMERA),"Permitir cámara",()->{basicSequence=false;if(granted(Manifest.permission.CAMERA))openAppSettings();else requestCamera();});
        if(hasSms())card("SMS Web","Enviar, recibir y leer SMS de una línea empresarial dedicada. No habilita una conexión por sí solo.",smsGranted(),"Configurar permisos SMS",this::askSms);
        card("Leer avisos de pagos · DEZGRE PAY","Android concede un acceso especial a notificaciones. DEZGRE PAY solo debe procesar pagos de cuentas empresariales autorizadas; este acceso no activa ninguna cuenta bancaria.",PayCapture.hasPermission(this),"Abrir acceso a notificaciones",this::askPay);
        button(root,"Continuar a DEZGRE",true,this::complete);
        button(root,"Omitir por ahora",false,this::complete);
        button(root,"Ajustes de permisos de Android",false,this::openAppSettings);
        setContentView(scroll);
    }
    private void requestPush(){
        if(pending)return;
        if(Build.VERSION.SDK_INT>=33&&!granted(Manifest.permission.POST_NOTIFICATIONS)){
            pending=true;requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},BASIC);return;
        }
        if(basicSequence)requestCamera();
        else if(!DezgreNotificationManager.hasPermission(this))openAppSettings();
        else render();
    }
    private void requestCamera(){
        if(pending)return;
        basicSequence=false;
        if(hasCamera()&&!granted(Manifest.permission.CAMERA)){
            pending=true;requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA);return;
        }
        render();
    }
    private void askSms(){
        if(pending)return;
        if(smsGranted()){openAppSettings();return;}
        new AlertDialog.Builder(this).setTitle("Permisos de SMS Web")
          .setMessage("Autoriza únicamente si este teléfono y su línea se destinan a los SMS de la empresa. Los SMS personales y códigos de seguridad no deben compartirse en el CRM. Android puede restringir estos permisos; no cambiaremos tu aplicación de mensajes predeterminada desde esta pantalla. Si no utilizas SMS Web, elige Ahora no.")
          .setNegativeButton("Ahora no",null)
          .setPositiveButton("Autorizar teléfono empresarial",(d,w)->{
              ArrayList<String> missing=new ArrayList<>();
              for(String p:SMS_PERMISSIONS)if(!granted(p))missing.add(p);
              if(missing.isEmpty())return;
              pending=true;
              getSharedPreferences("sms_native_sync_permissions",MODE_PRIVATE).edit().putBoolean("asked_read_sms",true).apply();
              requestPermissions(missing.toArray(new String[0]),SMS);
          }).show();
    }
    private void askPay(){
        if(pending)return;
        new AlertDialog.Builder(this).setTitle("Acceso a notificaciones de Android")
          .setMessage("Este permiso especial permite a Android entregar avisos de otras aplicaciones a DEZGRE. Solo se habilita el procesamiento de pagos tras vincular una cuenta empresarial en el CRM y aprobarla en el teléfono. No autorices este acceso si no quieres utilizar DEZGRE PAY. Puedes revocarlo cuando quieras en Android.")
          .setNegativeButton("Ahora no",null)
          .setPositiveButton("Abrir ajustes",(d,w)->{
              try{startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}
              catch(Exception e){Toast.makeText(this,"Abre Ajustes de Android > Acceso a notificaciones.",Toast.LENGTH_LONG).show();}
          }).show();
    }
    private void openAppSettings(){
        try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName())));}
        catch(Exception ignored){}
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);pending=false;
        if(code==BASIC){
            if(!DezgreNotificationManager.hasPermission(this))Toast.makeText(this,"Notificaciones no autorizadas. Puedes continuar.",Toast.LENGTH_SHORT).show();
            if(basicSequence){requestCamera();return;}
        }else if(code==CAMERA&&!granted(Manifest.permission.CAMERA)){
            Toast.makeText(this,"Cámara no autorizada. Puedes activarla luego en Ajustes.",Toast.LENGTH_SHORT).show();
        }else if(code==SMS&&!smsGranted()){
            Toast.makeText(this,"Permisos SMS pendientes. Revisa la configuración de SMS Web cuando vincules el teléfono.",Toast.LENGTH_LONG).show();
        }
        render();
    }
    @Override public void onBackPressed(){if(!pending)complete();}
}
