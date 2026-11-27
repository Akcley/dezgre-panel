package com.dezgre.mobile;

import android.content.Context;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Only the normalized event is persisted for retries. Recheck revocation before upload. */
public final class PayUploadWorker extends Worker {
    public PayUploadWorker(Context context,WorkerParameters parameters){super(context,parameters);}
    @Override public Result doWork(){
        Context c=getApplicationContext();
        String token=PayCapture.bearer(c),scope=PayCapture.scope(token);
        String expected=getInputData().getString("scope");
        long when=getInputData().getLong("occurredAt",0);
        if(scope.isEmpty()||!scope.equals(expected)||!PayCapture.hasPermission(c)||when<System.currentTimeMillis()-7L*86400000)return Result.success();
        try{
            JSONObject config=PayCapture.request(token,null);
            if(!config.optBoolean("captureEnabled"))return Result.success();
            PayCapture.Account match=null;
            for(PayCapture.Account a:PayCapture.accounts(config))
                if(a.id.equals(getInputData().getString("accountId"))&&a.signature.equals(getInputData().getString("adapter"))&&a.consented&&a.enabled&&a.version==getInputData().getInt("adapterVersion",1))match=a;
            if(match==null||PayCapture.receiverHash(c,scope,match).isEmpty())return Result.success();
            if(!scope.equals(PayCapture.scope(PayCapture.bearer(c)))||!PayCapture.hasPermission(c))return Result.success();
            long cents=getInputData().getLong("amountCents",0);
            if(cents<1||cents>100000000)return Result.success();
            SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US);format.setTimeZone(TimeZone.getTimeZone("UTC"));
            JSONObject event=new JSONObject();
            event.put("action","event");event.put("accountId",match.id);event.put("eventId",getInputData().getString("eventId"));
            event.put("provider",match.provider);event.put("amountCents",cents);event.put("occurredAt",format.format(new Date(when)));
            event.put("reference",JSONObject.NULL);event.put("businessAccountMatched",true);event.put("direction","INCOMING");event.put("currency","PEN");
            if(match.version==2){
                event.put("adapterVersion",2);
                String masked=getInputData().getString("senderLabel");
                if(masked!=null&&masked.length()<=80&&masked.matches("[\\p{L}\\p{M}][\\p{L}\\p{M} .'-]*\\*{1,8}"))event.put("senderLabel",masked);
                String code=getInputData().getString("paymentVerificationCode");
                if("YAPE".equals(match.provider)&&code!=null&&code.matches("[0-9]{3}"))event.put("paymentVerificationCode",code);
            }
            if(match.version==3&&match.rule!=null){
                event.put("adapterVersion",3);event.put("adapterRevision",match.rule.revision);
                String masked=getInputData().getString("senderLabel");
                if(match.rule.senderAllowed&&UniversalPayRule.masked(masked))event.put("senderLabel",masked);
                String title=getInputData().getString("notificationTitle");
                if(title!=null&&match.rule.titles.contains(title))event.put("notificationTitle",title);
                String code=getInputData().getString("paymentVerificationCode");
                if(match.rule.receiptAllowed()&&code!=null&&code.matches("[0-9]{3}"))event.put("paymentVerificationCode",code);
            }
            PayCapture.request(token,event);
            return Result.success();
        }catch(ApiClient.ApiException error){
            if(error.status==400||error.status==403||error.status==404||error.status==409||error.status==413)return Result.success();
            return Result.retry();
        }catch(Exception ignored){return Result.retry();}
    }
}
