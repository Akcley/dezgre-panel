package com.dezgre.mobile;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.os.Build;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

final class PayCapture {
    static final String ENDPOINT="/mobile/payments?engine=3";
    private static final String PREFS="dezgre_pay_local_consent_v1";
    private PayCapture(){}

    /** Reports the listener state. A just-started process says nothing until Android had time to bind it. */
    private static String endpoint(){
        if(PayNotificationListener.alive())return ENDPOINT+"&listener=1";
        if(Build.VERSION.SDK_INT>=24&&android.os.SystemClock.elapsedRealtime()-android.os.Process.getStartElapsedRealtime()>8000)return ENDPOINT+"&listener=0";
        return ENDPOINT;
    }
    static String scope(String bearer){
        try{
            String[] parts=bearer.split("\\.");
            if(parts.length!=3||!parts[0].equals("v1"))return "";
            JSONObject p=new JSONObject(new String(Base64.decode(parts[1],Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING),StandardCharsets.UTF_8));
            String family=p.optString("refreshFamilyId","");
            if(!family.matches("[0-9a-fA-F-]{36}")||!"access".equals(p.optString("typ"))||
                !"dezgre-api-v1".equals(p.optString("aud"))||p.optLong("storeId")<=0||p.optString("userId").isEmpty())return "";
            return NotificationSoundCache.hash(p.optString("userId")+"\n"+p.optLong("storeId")+"\n"+family);
        }catch(Exception ignored){return "";}
    }
    static String bearer(Context context){
        String token=new SecureTokenStore(context).load();
        return token==null?"":token;
    }
    static boolean hasPermission(Context context){
        try{
            String enabled=Settings.Secure.getString(context.getContentResolver(),"enabled_notification_listeners");
            ComponentName wanted=new ComponentName(context,PayNotificationListener.class);
            if(enabled!=null)for(String item:enabled.split(":"))
                if(wanted.equals(ComponentName.unflattenFromString(item)))return true;
        }catch(Exception ignored){}
        return false;
    }
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREFS,Context.MODE_PRIVATE);}
    static final class Account {
        final String id,provider,label,pkg,incoming,amount,receiver,signature;
        final boolean consented,enabled;
        final int version;
        final String mode,title,suffix,providerName;
        final UniversalPayRule rule;
        boolean receiverRequired(){return version==1||(rule!=null&&rule.receiverRequired());}
        Account(JSONObject j,JSONObject a){
            id=j.optString("id");provider=j.optString("provider");label=j.optString("label");providerName=j.optString("providerName",provider);
            consented=j.optBoolean("consented");enabled=j.optBoolean("captureEnabled",true);
            version=a.optInt("version");mode=a.optString("mode");title=PayNoticeParser.normalize(a.optString("title"));suffix=PayNoticeParser.normalize(a.optString("discardSuffix"));
            rule=version==3?UniversalPayRule.from(a):null;
            pkg=a.optString("packageName");incoming=PayNoticeParser.normalize(a.optString("incomingMarker"));
            amount=PayNoticeParser.normalize(a.optString("amountMarker"));receiver=PayNoticeParser.normalize(a.optString("receiverMarker"));
            signature=NotificationSoundCache.hash(provider+"\n"+pkg+"\n"+incoming+"\n"+amount+"\n"+receiver+(version==2?"\n2\n"+mode+"\n"+title+"\n"+suffix+"\nreceipt-verification-v1":version==3&&rule!=null?"\n3\n"+rule.fingerprint():""));
        }
    }
    static List<Account> accounts(JSONObject j){
        List<Account> result=new ArrayList<>();
        if(j==null||j.optInt("catalogVersion")!=1)return result;
        JSONArray list=j.optJSONArray("accounts");
        if(list==null)return result;
        for(int i=0;i<list.length()&&i<100;i++){
            JSONObject item=list.optJSONObject(i);
            if(item==null||!item.optBoolean("captureSupported"))continue;
            JSONObject a=item.optJSONObject("adapter");
            if(a==null||(a.optInt("version")!=1&&a.optInt("version")!=2&&a.optInt("version")!=3))continue;
            Account account=new Account(item,a);
            if(account.version==3){
                if(account.rule!=null&&account.id.matches("[0-9a-fA-F-]{36}")&&account.provider.matches("[A-Z][A-Z0-9_]{1,39}"))result.add(account);
                continue;
            }
            if(!account.id.matches("[0-9a-fA-F-]{36}")||account.provider.isEmpty()||
                !account.pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+")||
                account.incoming.length()<2||account.amount.length()<2||(account.version==1&&account.receiver.length()<2)||
                account.incoming.length()>120||account.amount.length()>120||account.receiver.length()>120)continue;
            if(account.version==2&&(!"YAPE".equals(account.provider)||!"com.bcp.innovacxion.yapeapp".equals(account.pkg)||!"EXCLUSIVE_BUSINESS_APP".equals(account.mode)||!"Confirmación de Pago".equals(account.title)||!"te envió un pago por".equals(account.incoming)||!"S/".equals(account.amount)||!"El cód. de seguridad es:".equals(account.suffix)))continue;
            result.add(account);
        }
        return result;
    }
    static String receiverHash(Context c,String scope,Account account){
        if(scope.isEmpty())return "";
        String value=prefs(c).getString(scope+"."+account.id,"");
        String prefix=account.signature+":";
        return value.startsWith(prefix)&&value.length()==prefix.length()+64?value.substring(prefix.length()):"";
    }
    static boolean approve(Context c,String scope,Account account,String hash){
        if(scope.isEmpty()||hash.length()!=64)return false;
        String key=scope+"."+account.id;
        return prefs(c).edit().putString(key,account.signature+":"+hash)
            .putLong(key+".since",System.currentTimeMillis()).remove(key+".revoked").commit();
    }
    static synchronized long captureSince(Context c,String scope,Account a){
        if(receiverHash(c,scope,a).isEmpty())return Long.MAX_VALUE;
        String key=scope+"."+a.id+".since";long since=prefs(c).getLong(key,0);
        if(since==0){
            since=System.currentTimeMillis();
            // Existing consent has no historical timestamp. Start at this installed version, not at arbitrary older notices.
            try{long updated=c.getPackageManager().getPackageInfo(c.getPackageName(),0).lastUpdateTime;if(updated>0&&updated<=since)since=updated;}catch(Exception ignored){}
            if(!prefs(c).edit().putLong(key,since).commit())return Long.MAX_VALUE;
        }
        return since;
    }
    static boolean locallyRevoked(Context c,String scope,String accountId){return prefs(c).getBoolean(scope+"."+accountId+".revoked",false);}
    static void revoke(Context c,String scope,Account account){String key=scope+"."+account.id;prefs(c).edit().remove(key).remove(key+".since").putBoolean(key+".revoked",true).commit();}
    static JSONObject request(String bearer,JSONObject body)throws Exception{
        if(scope(bearer).isEmpty())throw new ApiClient.ApiException(401,"DEVICE_SESSION_REQUIRED","Sesión móvil requerida");
        ApiClient api=new ApiClient();
        CountDownLatch done=new CountDownLatch(1);
        AtomicReference<JSONObject> result=new AtomicReference<>();
        AtomicReference<ApiClient.ApiException> failure=new AtomicReference<>();
        ApiClient.Callback cb=new ApiClient.Callback(){
            public void onSuccess(JSONObject j){result.set(j);done.countDown();}
            public void onError(ApiClient.ApiException e){failure.set(e);done.countDown();}
        };
        try{
            if(body==null)api.get(endpoint(),bearer,cb);else api.post(endpoint(),bearer,body,cb);
            if(!done.await(40,TimeUnit.SECONDS))throw new java.io.IOException("Timeout");
            if(failure.get()!=null)throw failure.get();
            if(result.get()==null)throw new java.io.IOException("Empty response");
            return result.get();
        }finally{api.shutdown();}
    }
    static JSONObject request(Context context,String bearer,JSONObject body)throws Exception{
        String expected=scope(bearer);
        if(expected.isEmpty())throw new ApiClient.ApiException(401,"DEVICE_SESSION_REQUIRED","Sesión móvil requerida");
        try{return request(bearer,body);}catch(ApiClient.ApiException error){
            if(error.status!=401)throw error;
            String current=bearer(context);
            if(!expected.equals(scope(current)))throw error;
            if(!current.equals(bearer))return request(current,body);
            CountDownLatch done=new CountDownLatch(1);AtomicReference<String> refreshed=new AtomicReference<>();
            {
                MobileSessionCoordinator.refreshForAccess(context,new SecureTokenStore(context),bearer,new MobileSessionCoordinator.RefreshCallback(){
                    public void onSuccess(String access){refreshed.set(access);done.countDown();}
                    public void onAuthRequired(){done.countDown();}
                    public void onTemporaryFailure(){done.countDown();}
                });
                if(!done.await(45,TimeUnit.SECONDS))throw new java.io.IOException("Refresh timeout");
                String access=refreshed.get();
                if(access==null||!expected.equals(scope(access))||!expected.equals(scope(bearer(context))))throw error;
                return request(access,body);
            }
        }
    }
    static JSONObject hello(Context context,String bearer)throws Exception{
        JSONObject j=new JSONObject();
        j.put("action","hello");j.put("label",Build.MANUFACTURER+" "+Build.MODEL);
        return request(context,bearer,j);
    }
    static boolean consent(Context context,String bearer,Account account,boolean accepted)throws Exception{
        JSONObject j=new JSONObject();
        j.put("action","consent");j.put("accountId",account.id);j.put("accept",accepted);
        if(accepted){j.put("businessOnly",true);j.put("permissionGranted",true);if(account.version==2){j.put("adapterVersion",2);j.put("exclusiveApp",true);}else if(account.version==3&&account.rule!=null){j.put("adapterVersion",3);j.put("adapterRevision",account.rule.revision);j.put(account.receiverRequired()?"receiverIdentified":"exclusiveApp",true);}}
        return request(context,bearer,j).optBoolean("ok");
    }
}
