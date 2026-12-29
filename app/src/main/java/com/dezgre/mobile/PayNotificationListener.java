package com.dezgre.mobile;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.work.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Processes live and still-active authorized notices; no app inventory or dismissed history. */
public final class PayNotificationListener extends NotificationListenerService {
    private static final long REFRESH_MS=120000;
    private static volatile PayNotificationListener active;
    private final java.util.concurrent.atomic.AtomicBoolean refreshing=new java.util.concurrent.atomic.AtomicBoolean();
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private volatile Snapshot snapshot=null;
    private volatile boolean connected=false;
    private android.net.ConnectivityManager connectivity;
    private android.net.ConnectivityManager.NetworkCallback networkCallback;
    private static volatile long lastToggle=0;
    static boolean alive(){PayNotificationListener l=active;return l!=null&&l.connected;}
    static long lastDetected(android.content.Context context){return context.getSharedPreferences("dezgre_pay_status_v1",MODE_PRIVATE).getLong("detected",0);}
    /** Android often leaves a killed listener unbound and ignores requestRebind.
     * Switching the component off and on again makes the system bind it. */
    static synchronized void forceRebind(android.content.Context context,boolean manual){
        if(alive()&&!manual)return;
        if(!PayCapture.hasPermission(context))return;
        long now=SystemClock.elapsedRealtime();
        if(!manual&&lastToggle!=0&&now-lastToggle<600000)return;
        lastToggle=now;
        android.content.ComponentName component=new android.content.ComponentName(context,PayNotificationListener.class);
        android.content.pm.PackageManager manager=context.getPackageManager();
        try{manager.setComponentEnabledSetting(component,android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,android.content.pm.PackageManager.DONT_KILL_APP);}
        catch(Exception ignored){}
        finally{try{manager.setComponentEnabledSetting(component,android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,android.content.pm.PackageManager.DONT_KILL_APP);}catch(Exception ignored){}}
        if(android.os.Build.VERSION.SDK_INT>=24)try{requestRebind(component);}catch(Exception ignored){}
    }
    static void requestRefresh(android.content.Context context){
        PayNotificationListener l=active;
        if(l!=null&&l.connected){l.timer.removeCallbacks(l.refresh);l.timer.post(l.refresh);}
        else if(PayCapture.hasPermission(context)&&android.os.Build.VERSION.SDK_INT>=24){
            try{requestRebind(new android.content.ComponentName(context,PayNotificationListener.class));}catch(Exception ignored){}
            android.content.Context app=context.getApplicationContext();
            new Handler(Looper.getMainLooper()).postDelayed(()->forceRebind(app,false),8000);
        }
        if(PayCapture.hasPermission(context))PayRecoveryWorker.schedule(context);
    }
    private static final class Snapshot{
        final String scope;final List<PayCapture.Account> accounts;final long timestamp;
        Snapshot(String scope,List<PayCapture.Account> accounts,long timestamp){this.scope=scope;this.accounts=accounts;this.timestamp=timestamp;}
        boolean valid(String expected,long now){return PayDeliveryState.leaseValid(scope,expected,timestamp,now);}
    }
    private android.content.SharedPreferences cache(){return getSharedPreferences("dezgre_pay_authorized_config_v1",MODE_PRIVATE);}
    private Snapshot readSnapshot(String scope,JSONObject j,long timestamp){
        if(j==null||j.optInt("catalogVersion")!=1||j.optJSONArray("accounts")==null||!(j.opt("captureEnabled") instanceof Boolean))return null;
        List<PayCapture.Account> accounts=new ArrayList<>();
        if(j.optBoolean("captureEnabled"))for(PayCapture.Account a:PayCapture.accounts(j))
            if(a.enabled&&a.consented&&!PayCapture.receiverHash(this,scope,a).isEmpty()){PayCapture.captureSince(this,scope,a);accounts.add(a);}
        return new Snapshot(scope,accounts,timestamp);
    }
    private void restore(){
        String scope=PayCapture.scope(PayCapture.bearer(this));
        if(scope.isEmpty()||!scope.equals(cache().getString("scope",""))||!PayCapture.hasPermission(this))return;
        try{
            Snapshot s=readSnapshot(scope,new JSONObject(cache().getString("config","")),cache().getLong("timestamp",0));
            if(s!=null&&s.valid(scope,System.currentTimeMillis()))snapshot=s;
        }catch(Exception ignored){}
    }
    private void clearSnapshot(){snapshot=null;cache().edit().clear().commit();}
    private final Runnable refresh=new Runnable(){public void run(){
        if(!connected)return;
        timer.removeCallbacks(this);timer.postDelayed(this,REFRESH_MS);
        if(!refreshing.compareAndSet(false,true))return;
        // Review active notices even if the server is temporarily unavailable.
        recoverActive();
        executor.execute(()->{
            try{
                String token=PayCapture.bearer(PayNotificationListener.this),scope=PayCapture.scope(token);
                if(scope.isEmpty()||!PayCapture.hasPermission(PayNotificationListener.this)){clearSnapshot();return;}
                JSONObject j=PayCapture.request(PayNotificationListener.this,token,null);
                long now=System.currentTimeMillis();Snapshot fresh=readSnapshot(scope,j,now);
                if(fresh==null)throw new java.io.IOException("Invalid catalog");
                if(connected&&scope.equals(PayCapture.scope(PayCapture.bearer(PayNotificationListener.this)))&&PayCapture.hasPermission(PayNotificationListener.this)){
                    // Persist server configuration, not notification contents. Only authorized accounts enter the snapshot.
                    cache().edit().putString("scope",scope).putString("config",j.toString()).putLong("timestamp",now).commit();
                    snapshot=fresh;timer.post(()->recoverActive());
                }
            }catch(ApiClient.ApiException error){
                if(error.status==403||(error.status==401&&PayCapture.scope(PayCapture.bearer(PayNotificationListener.this)).isEmpty()))clearSnapshot();
            }catch(Exception ignored){}finally{refreshing.set(false);}
        });
    }};
    private void recoverActive(){
        if(!connected||!PayCapture.hasPermission(this))return;
        try{StatusBarNotification[] notices=getActiveNotifications();if(notices!=null)for(StatusBarNotification n:notices)process(n,true);}catch(Exception ignored){}
    }
    @Override public void onListenerConnected(){
        connected=true;active=this;restore();
        connectivity=(android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        if(connectivity!=null&&networkCallback==null){
            networkCallback=new android.net.ConnectivityManager.NetworkCallback(){@Override public void onAvailable(android.net.Network network){requestRefresh(PayNotificationListener.this);}};
            try{if(android.os.Build.VERSION.SDK_INT>=24)connectivity.registerDefaultNetworkCallback(networkCallback);
                else connectivity.registerNetworkCallback(new android.net.NetworkRequest.Builder().addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),networkCallback);
            }catch(Exception ignored){networkCallback=null;}
        }
        PayRecoveryWorker.schedule(this);requestRefresh(this);
    }
    private void unregisterNetwork(){if(connectivity!=null&&networkCallback!=null)try{connectivity.unregisterNetworkCallback(networkCallback);}catch(Exception ignored){}networkCallback=null;}
    @Override public void onListenerDisconnected(){
        if(active==this)active=null;connected=false;snapshot=null;timer.removeCallbacks(refresh);unregisterNetwork();
        timer.postDelayed(()->{if(!connected&&PayCapture.hasPermission(this))requestRefresh(this);},15000);
    }
    @Override public void onDestroy(){if(active==this)active=null;connected=false;snapshot=null;unregisterNetwork();timer.removeCallbacksAndMessages(null);executor.shutdownNow();super.onDestroy();}

    interface ReceiverHashes { String get(PayCapture.Account account); }
    static final class Match {
        final PayCapture.Account account;
        final PayNoticeParser.Incoming payment;
        Match(PayCapture.Account account,PayNoticeParser.Incoming payment){this.account=account;this.payment=payment;}
    }
    static Match select(List<PayCapture.Account> accounts,String pkg,String heading,String message,ReceiverHashes hashes){
        Match selected=null;
        for(PayCapture.Account a:accounts){
            if(!a.pkg.equals(pkg)||!a.enabled||!a.consented)continue;
            String hash=hashes.get(a);
            if(hash==null||hash.isEmpty())continue;
            PayNoticeParser.Incoming incoming=null;
            if(a.version==2)incoming=PayNoticeParser.yape(heading,message,a.title,a.incoming,a.amount,a.suffix);
            else if(a.version==3&&a.rule!=null)incoming=a.rule.parse(heading,message,hash);
            else if(a.version==1){
                Long amount=PayNoticeParser.amount(heading,message,a.incoming,a.amount,a.receiver,hash);
                if(amount!=null)incoming=new PayNoticeParser.Incoming(amount,null,null);
            }
            if(incoming==null)continue;
            if(selected!=null)return null; // Same package is allowed, but ambiguous payment matches are not.
            selected=new Match(a,incoming);
        }
        return selected;
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn){process(sbn,false);}
    private void process(StatusBarNotification sbn,boolean recovery){
        if(sbn==null||!connected)return;
        Snapshot s=snapshot;
        if(s==null||!s.valid(PayCapture.scope(PayCapture.bearer(this)),System.currentTimeMillis())||!PayCapture.hasPermission(this))return;
        if(!s.scope.equals(PayCapture.scope(PayCapture.bearer(this))))return;
        String pkg=sbn.getPackageName();
        if(pkg==null||getPackageName().equals(pkg))return;
        boolean permitted=false;
        for(PayCapture.Account a:s.accounts)if(a.pkg.equals(pkg)&&a.enabled&&a.consented&&!PayCapture.receiverHash(this,s.scope,a).isEmpty()){permitted=true;break;}
        if(!permitted)return;
        Notification n=sbn.getNotification();
        if(n==null||(n.flags&Notification.FLAG_GROUP_SUMMARY)!=0||(n.flags&Notification.FLAG_ONGOING_EVENT)!=0)return;
        Bundle extras=n.extras;if(extras==null)return;
        CharSequence title=extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence body=extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if(body==null)body=extras.getCharSequence(Notification.EXTRA_TEXT);
        String heading=title==null?"":title.toString(),message=body==null?"":body.toString();
        Match selected=select(s.accounts,pkg,heading,message,a->PayCapture.receiverHash(this,s.scope,a));
        if(selected==null)return;
        PayCapture.Account match=selected.account;
        long cents=selected.payment.cents;
        String sender=selected.payment.sender,verificationCode=selected.payment.verificationCode;
        long now=System.currentTimeMillis(),date=n.when>0?n.when:sbn.getPostTime();
        if(!PayDeliveryState.withinCaptureWindow(date,sbn.getPostTime(),PayCapture.captureSince(this,s.scope,match),now))return;
        String eventId=PayDeliveryState.eventId(s.scope,match.id,sbn.getKey(),date);
        if(PayDeliveryState.acknowledged(this,eventId))return;
        Data data=new Data.Builder().putString("scope",s.scope).putString("accountId",match.id)
            .putString("adapter",match.signature).putString("eventId",eventId)
            .putInt("adapterVersion",match.version).putLong("amountCents",cents).putLong("occurredAt",date)
            .putString("senderLabel",sender).putString("paymentVerificationCode",verificationCode).putString("notificationTitle",selected.payment.notificationTitle).build();
        Constraints network=new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        OneTimeWorkRequest job=new OneTimeWorkRequest.Builder(PayUploadWorker.class).setConstraints(network)
            .setInputData(data).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build();
        WorkManager.getInstance(this).enqueueUniqueWork("dezgre-pay-"+eventId,ExistingWorkPolicy.KEEP,job);
        getSharedPreferences("dezgre_pay_status_v1",MODE_PRIVATE).edit().putLong("detected",now).apply();
    }
}
