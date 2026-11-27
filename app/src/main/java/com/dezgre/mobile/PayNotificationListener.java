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

/** Never inventories applications or reads historical notifications. New notices only. */
public final class PayNotificationListener extends NotificationListenerService {
    private static final long MAX_AGE=180000, REFRESH_MS=120000;
    private static volatile PayNotificationListener active;
    private final java.util.concurrent.atomic.AtomicBoolean refreshing=new java.util.concurrent.atomic.AtomicBoolean();
    static void requestRefresh(){PayNotificationListener l=active;if(l!=null){l.timer.removeCallbacks(l.refresh);l.timer.post(l.refresh);}}
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private volatile Snapshot snapshot=null;
    private volatile boolean connected=false;
    private static final class Snapshot{
        final String scope;final List<PayCapture.Account> accounts;final long timestamp;
        Snapshot(String scope,List<PayCapture.Account> accounts){this.scope=scope;this.accounts=accounts;timestamp=SystemClock.elapsedRealtime();}
    }
    private final Runnable refresh=new Runnable(){public void run(){
        if(!connected)return;
        if(!refreshing.compareAndSet(false,true)){timer.postDelayed(this,REFRESH_MS);return;}
        executor.execute(()->{
            try{
                String token=PayCapture.bearer(PayNotificationListener.this),scope=PayCapture.scope(token);
                if(scope.isEmpty()||!PayCapture.hasPermission(PayNotificationListener.this)){snapshot=null;return;}
                JSONObject j=PayCapture.request(token,null);
                List<PayCapture.Account> accounts=new ArrayList<>();
                if(j.optBoolean("captureEnabled"))for(PayCapture.Account a:PayCapture.accounts(j))
                    if(a.enabled&&a.consented&&!PayCapture.receiverHash(PayNotificationListener.this,scope,a).isEmpty())accounts.add(a);
                snapshot=connected&&scope.equals(PayCapture.scope(PayCapture.bearer(PayNotificationListener.this)))?new Snapshot(scope,accounts):null;
            }catch(Exception ignored){snapshot=null;}finally{refreshing.set(false);}
        });
        timer.postDelayed(this,REFRESH_MS);
    }};
    @Override public void onListenerConnected(){connected=true;active=this;timer.removeCallbacks(refresh);timer.post(refresh);}
    @Override public void onListenerDisconnected(){if(active==this)active=null;connected=false;snapshot=null;timer.removeCallbacks(refresh);}
    @Override public void onDestroy(){if(active==this)active=null;connected=false;snapshot=null;timer.removeCallbacksAndMessages(null);executor.shutdownNow();super.onDestroy();}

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

    @Override public void onNotificationPosted(StatusBarNotification sbn){
        if(sbn==null||!connected)return;
        Snapshot s=snapshot;
        if(s==null||SystemClock.elapsedRealtime()-s.timestamp>MAX_AGE||!PayCapture.hasPermission(this))return;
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
        if(date>now+120000||date<now-7L*86400000)return;
        String eventId=UUID.nameUUIDFromBytes((s.scope+"\n"+match.id+"\n"+sbn.getKey()+"\n"+date).getBytes(StandardCharsets.UTF_8)).toString();
        Data data=new Data.Builder().putString("scope",s.scope).putString("accountId",match.id)
            .putString("adapter",match.signature).putString("eventId",eventId)
            .putInt("adapterVersion",match.version).putLong("amountCents",cents).putLong("occurredAt",date)
            .putString("senderLabel",sender).putString("paymentVerificationCode",verificationCode).putString("notificationTitle",selected.payment.notificationTitle).build();
        Constraints network=new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        OneTimeWorkRequest job=new OneTimeWorkRequest.Builder(PayUploadWorker.class).setConstraints(network)
            .setInputData(data).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build();
        WorkManager.getInstance(this).enqueueUniqueWork("dezgre-pay-"+eventId,ExistingWorkPolicy.KEEP,job);
    }
}
