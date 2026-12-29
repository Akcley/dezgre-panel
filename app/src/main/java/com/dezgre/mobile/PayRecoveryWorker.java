package com.dezgre.mobile;
import android.content.Context;
import androidx.work.*;
import java.util.concurrent.TimeUnit;
/** Best-effort recovery, respecting Android permission and its background scheduling limits. */
public final class PayRecoveryWorker extends Worker {
    public PayRecoveryWorker(Context context,WorkerParameters params){super(context,params);}
    static void schedule(Context context){
        PeriodicWorkRequest job=new PeriodicWorkRequest.Builder(PayRecoveryWorker.class,15,TimeUnit.MINUTES).build();
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("dezgre-pay-recovery",ExistingPeriodicWorkPolicy.KEEP,job);
    }
    @Override public Result doWork(){
        Context c=getApplicationContext();
        if(PayCapture.hasPermission(c))PayNotificationListener.requestRefresh(c);
        if(!PayNotificationListener.alive()){
            // Keep the process up long enough to rebind, then tell the panel how it went.
            try{Thread.sleep(10000);PayNotificationListener.forceRebind(c,false);Thread.sleep(5000);}catch(InterruptedException ignored){return Result.success();}
        }
        try{String token=PayCapture.bearer(c);if(!PayCapture.scope(token).isEmpty())PayCapture.request(c,token,null);}catch(Exception ignored){}
        return Result.success();
    }
}
