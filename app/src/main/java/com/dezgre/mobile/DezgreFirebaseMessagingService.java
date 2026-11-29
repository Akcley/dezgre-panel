package com.dezgre.mobile;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import org.json.JSONObject;

import java.util.Map;

public final class DezgreFirebaseMessagingService extends FirebaseMessagingService {
    @Override
    public void onNewToken(String token) {
        super.onNewToken(token);
        PushRegistrationCoordinator.onTokenRotated(this, token);
        SmsGatewayRuntime.heartbeat(this, token);
    }

    @Override
    public void onMessageReceived(RemoteMessage remoteMessage) {
        super.onMessageReceived(remoteMessage);
        if (remoteMessage == null) return;

        Map<String, String> rawData = remoteMessage.getData();
        if(rawData!=null&&"PAY_CONFIG_CHANGED".equals(rawData.get("kind"))){PayNotificationListener.requestRefresh(this);PanelWebActivity.refreshPaymentRequests();return;}
        if(rawData!=null&&"PAY_AUTHORIZATION_REQUEST".equals(rawData.get("eventType"))){PayNotificationListener.requestRefresh(this);PanelWebActivity.refreshPaymentRequests();}
        if (rawData != null && "SMS_GATEWAY_COMMAND".equals(rawData.get("kind"))) {
            SmsGatewayRuntime.handleCommand(this, rawData.get("smsCommandId"));
            return;
        }

        JSONObject payload = new JSONObject();
        try {
            for (Map.Entry<String, String> entry : remoteMessage.getData().entrySet()) {
                payload.put(entry.getKey(), entry.getValue());
            }
            RemoteMessage.Notification notification = remoteMessage.getNotification();
            if (notification != null) {
                if (!payload.has("title") && notification.getTitle() != null) {
                    payload.put("title", notification.getTitle());
                }
                if (!payload.has("body") && notification.getBody() != null) {
                    payload.put("body", notification.getBody());
                }
            }
        } catch (Exception ignored) {
            return;
        }

        DezgreNotificationManager.showPayload(this, payload);
    }
}
