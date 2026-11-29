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
        return Result.success();
    }
}
