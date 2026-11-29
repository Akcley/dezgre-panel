package com.dezgre.mobile;
import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.json.JSONObject;
final class PayDeliveryState {
    static String eventId(String scope,String account,String key,long date){
        return UUID.nameUUIDFromBytes((scope+"\n"+account+"\n"+key+"\n"+date).getBytes(StandardCharsets.UTF_8)).toString();
    }
    static boolean confirmed(JSONObject ack){return ack!=null&&(Boolean.TRUE.equals(ack.opt("accepted"))||Boolean.TRUE.equals(ack.opt("duplicate")));}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("dezgre_pay_ack_v1",Context.MODE_PRIVATE);}
    static boolean acknowledged(Context c,String id){return id!=null&&prefs(c).getLong(id,0)>0;}
    static synchronized boolean markAcknowledged(Context c,String id){
        if(id==null||!id.matches("[0-9a-fA-F-]{36}"))return false;
        SharedPreferences p=prefs(c);long now=System.currentTimeMillis();
        SharedPreferences.Editor edit=p.edit().putLong(id,now);
        for(Map.Entry<String,?> entry:p.getAll().entrySet())if(entry.getValue() instanceof Long&&(Long)entry.getValue()<now-8L*86400000)edit.remove(entry.getKey());
        return edit.commit();
    }
}
