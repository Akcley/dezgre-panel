package com.dezgre.mobile;

import android.content.Context;

import org.json.JSONObject;

final class MobileSessionCoordinator {
    private static final String REFRESH_ENDPOINT = "/auth/refresh";
    private static final String LOGOUT_ENDPOINT = "/auth/logout";

    interface RefreshCallback {
        void onSuccess(String accessToken);
        void onAuthRequired();
        void onTemporaryFailure();
    }

    interface LogoutCallback {
        void onComplete(boolean success);
    }

    private static final Object REFRESH_LOCK=new Object();
    private static final java.util.Map<String,java.util.List<RefreshCallback>> REFRESHING=new java.util.HashMap<>();
    private MobileSessionCoordinator() {}

    static String persistAuthResponse(Context context, SecureTokenStore tokenStore, JSONObject json) throws Exception {
        if (json == null) throw new IllegalArgumentException("Missing auth response");
        String access = clean(json.optString("access_token", ""));
        String refresh = clean(json.optString("refresh_token", ""));
        long accessExpires = json.optLong("expires_in", 0L);
        long refreshExpires = json.optLong("refresh_expires_in", 0L);
        if (access.isEmpty()) throw new IllegalArgumentException("Missing access token");
        synchronized(REFRESH_LOCK){tokenStore.saveSession(access, refresh, accessExpires, refreshExpires);}
        return access;
    }

    static void refresh(Context context,ApiClient api,SecureTokenStore tokenStore,RefreshCallback callback){
        refreshForAccess(context,tokenStore,null,callback);
    }

    /** Serialize single-use refresh tokens across the foreground and payment workers. */
    static void refreshForAccess(Context context,SecureTokenStore tokenStore,String expectedAccess,RefreshCallback callback){
        final Context app=context.getApplicationContext();
        final SecureTokenStore.Session session;
        synchronized(REFRESH_LOCK){
            session=tokenStore.loadSession();
            if(expectedAccess!=null&&session.hasAccess()&&!expectedAccess.equals(session.accessToken)){
                callback.onSuccess(session.accessToken);return;
            }
            if(!session.hasRefresh()){callback.onAuthRequired();return;}
            java.util.List<RefreshCallback> pending=REFRESHING.get(session.refreshToken);
            if(pending!=null){pending.add(callback);return;}
            pending=new java.util.ArrayList<>();pending.add(callback);REFRESHING.put(session.refreshToken,pending);
        }
        JSONObject body=new JSONObject();
        try{body.put("refreshToken",session.refreshToken);body.put("deviceId",MobilePushRegistration.deviceId(app));}
        catch(Exception ignored){finishRefresh(session.refreshToken,null,false);return;}
        final ApiClient ownApi=new ApiClient();
        ownApi.post(REFRESH_ENDPOINT,null,body,new ApiClient.Callback(){
            @Override public void onSuccess(JSONObject json){
                String access=null;boolean terminal=false;
                try{
                    synchronized(REFRESH_LOCK){
                        SecureTokenStore.Session current=tokenStore.loadSession();
                        if(session.refreshToken.equals(current.refreshToken)){
                            try{access=persistAuthResponse(app,tokenStore,json);}
                            catch(Exception storageError){tokenStore.clear();terminal=true;}
                        }else if(current.hasAccess())access=current.accessToken;
                        else terminal=true;
                    }
                }finally{try{finishRefresh(session.refreshToken,access,terminal);}finally{ownApi.shutdown();}}
            }
            @Override public void onError(ApiClient.ApiException error){
                String access=null;boolean terminal=false;
                try{
                    synchronized(REFRESH_LOCK){
                        SecureTokenStore.Session current=tokenStore.loadSession();
                        if(!session.refreshToken.equals(current.refreshToken)){
                            if(current.hasAccess())access=current.accessToken;else terminal=true;
                        }else if(isTerminalRefreshFailure(error)){tokenStore.clear();terminal=true;}
                    }
                }finally{try{finishRefresh(session.refreshToken,access,terminal);}finally{ownApi.shutdown();}}
            }
        });
    }
    private static void finishRefresh(String key,String access,boolean terminal){
        java.util.List<RefreshCallback> callbacks;
        synchronized(REFRESH_LOCK){callbacks=REFRESHING.remove(key);}
        if(callbacks==null)return;
        for(RefreshCallback cb:callbacks)try{
            if(access!=null)cb.onSuccess(access);else if(terminal)cb.onAuthRequired();else cb.onTemporaryFailure();
        }catch(Exception ignored){}
    }

    static void logout(
            Context context,
            ApiClient api,
            SecureTokenStore tokenStore,
            String accessToken,
            LogoutCallback callback
    ) {
        String access = clean(accessToken);
        if (access.isEmpty()) {
            tokenStore.clear();
            callback.onComplete(true);
            return;
        }

        JSONObject body = new JSONObject();
        try {
            body.put("deviceId", MobilePushRegistration.deviceId(context));
        } catch (Exception ignored) {
            callback.onComplete(false);
            return;
        }

        api.post(LOGOUT_ENDPOINT, access, body, new ApiClient.Callback() {
            @Override
            public void onSuccess(JSONObject json) {
                MobilePushRegistration.invalidateRegistration(context, access);
                tokenStore.clear();
                callback.onComplete(true);
            }

            @Override
            public void onError(ApiClient.ApiException error) {
                // Do not erase local credentials unless the server logout succeeded.
                callback.onComplete(false);
            }
        });
    }

    private static boolean isTerminalRefreshFailure(ApiClient.ApiException error) {
        if (error == null) return false;
        return error.status == 401 || error.status == 403;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
