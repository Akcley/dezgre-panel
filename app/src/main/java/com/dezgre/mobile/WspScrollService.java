package com.dezgre.mobile;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayDeque;

/** Scrolls the WhatsApp Business chat list to the bottom, only after the user asks for it.
 * Nothing on screen is stored or sent; texts are compared in memory to detect the end. */
public final class WspScrollService extends AccessibilityService {
    static final String TARGET="com.whatsapp.w4b";
    private static final long STEP_MS=350,WAIT_STEP_MS=900,OPEN_MS=8000,MAX_MS=600000,AWAY_MS=6000;
    private static volatile WspScrollService active;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private LinearLayout pill;
    private TextView label,button;
    private long startedAt,awaySince;
    private boolean running,seen;
    private ScrollEnd end;

    static boolean ready(){return active!=null;}
    static boolean enabled(Context context){
        String list=Settings.Secure.getString(context.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if(list==null)return false;
        ComponentName wanted=new ComponentName(context,WspScrollService.class);
        for(String item:list.split(":"))if(wanted.equals(ComponentName.unflattenFromString(item)))return true;
        return false;
    }
    static boolean start(){
        WspScrollService service=active;
        if(service==null)return false;
        service.handler.post(service::begin);
        return true;
    }

    @Override protected void onServiceConnected(){super.onServiceConnected();active=this;}
    @Override public void onAccessibilityEvent(AccessibilityEvent event){}
    @Override public void onInterrupt(){stop();}
    @Override public void onDestroy(){stop();if(active==this)active=null;super.onDestroy();}

    private void begin(){
        stop();
        running=true;seen=false;end=null;awaySince=0;startedAt=SystemClock.elapsedRealtime();
        show("Abriendo WhatsApp Business…","Detener");
        handler.postDelayed(step,1200);
    }
    private final Runnable step=new Runnable(){public void run(){
        if(!running)return;
        long now=SystemClock.elapsedRealtime(),elapsed=now-startedAt;
        if(elapsed>MAX_MS){finish("Se detuvo a los 10 minutos. Vuelve a tocar para seguir.");return;}
        AccessibilityNodeInfo root=getRootInActiveWindow();
        AccessibilityNodeInfo list=null;
        if(root!=null&&root.getPackageName()!=null&&TARGET.contentEquals(root.getPackageName()))list=findList(root);
        if(list==null){
            if(!seen){
                if(elapsed>OPEN_MS){finish("No se encontró la lista de chats.");return;}
            }else{
                // Never act on another app: wait a moment for WhatsApp to come back, then give up.
                if(awaySince==0)awaySince=now;
                else if(now-awaySince>AWAY_MS){stop();return;}
            }
            handler.postDelayed(this,STEP_MS);return;
        }
        awaySince=0;
        if(!seen){seen=true;end=new ScrollEnd(now);}
        ScrollEnd.Move move=end.next(rows(list),now);
        if(move==ScrollEnd.Move.DONE){finish("Llegaste al final");return;}
        boolean waiting=end.waiting(now);
        label.setText(waiting?"Esperando más chats…":"Bajando hasta el final…");
        list.performAction(move==ScrollEnd.Move.NUDGE?AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD:AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
        handler.postDelayed(this,move==ScrollEnd.Move.NUDGE?STEP_MS+150:waiting?WAIT_STEP_MS:STEP_MS);
    }};

    /** The tallest vertical list on screen is the chat list; pagers and chip rows are ignored. */
    private static AccessibilityNodeInfo findList(AccessibilityNodeInfo root){
        ArrayDeque<AccessibilityNodeInfo> queue=new ArrayDeque<>();
        queue.add(root);
        AccessibilityNodeInfo best=null;
        int height=0,visited=0;
        Rect bounds=new Rect();
        while(!queue.isEmpty()&&visited++<600){
            AccessibilityNodeInfo node=queue.poll();
            CharSequence type=node.getClassName();
            if(node.isScrollable()&&type!=null&&(type.toString().contains("RecyclerView")||type.toString().contains("ListView"))){
                node.getBoundsInScreen(bounds);
                if(bounds.height()>height){height=bounds.height();best=node;}
            }
            for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo child=node.getChild(i);if(child!=null)queue.add(child);}
        }
        return best;
    }
    /** One code per visible text, enough to tell whether something new showed up. */
    private static java.util.List<Integer> rows(AccessibilityNodeInfo list){
        ArrayDeque<AccessibilityNodeInfo> queue=new ArrayDeque<>();
        queue.add(list);
        java.util.List<Integer> codes=new java.util.ArrayList<>();
        int visited=0;
        while(!queue.isEmpty()&&visited++<250){
            AccessibilityNodeInfo node=queue.poll();
            CharSequence text=node.getText();
            if(text!=null)codes.add(text.toString().hashCode());
            for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo child=node.getChild(i);if(child!=null)queue.add(child);}
        }
        return codes;
    }

    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private static GradientDrawable round(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(radius);return d;}
    private void show(String text,String action){
        hide();
        pill=new LinearLayout(this);pill.setGravity(Gravity.CENTER_VERTICAL);pill.setPadding(dp(18),dp(10),dp(10),dp(10));
        pill.setBackground(round(0xff0a0a0a,dp(30)));
        label=new TextView(this);label.setText(text);label.setTextColor(Color.WHITE);label.setTextSize(13);
        pill.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        button=new TextView(this);button.setText(action);button.setTextColor(0xff0a0a0a);button.setTextSize(13);
        button.setPadding(dp(16),dp(9),dp(16),dp(9));button.setBackground(round(Color.WHITE,dp(20)));
        button.setOnClickListener(v->stop());
        pill.addView(button);
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(getResources().getDisplayMetrics().widthPixels-dp(32),-2,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;p.y=dp(90);
        try{((WindowManager)getSystemService(WINDOW_SERVICE)).addView(pill,p);}catch(Exception ignored){pill=null;}
    }
    private void hide(){
        if(pill!=null)try{((WindowManager)getSystemService(WINDOW_SERVICE)).removeView(pill);}catch(Exception ignored){}
        pill=null;
    }
    private void finish(String message){
        running=false;handler.removeCallbacks(step);
        if(label!=null){label.setText(message);button.setText("Cerrar");}
        handler.postDelayed(this::hide,4000);
    }
    private void stop(){running=false;handler.removeCallbacksAndMessages(null);hide();}
}
