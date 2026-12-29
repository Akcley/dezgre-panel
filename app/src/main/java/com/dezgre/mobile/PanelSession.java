package com.dezgre.mobile;

import android.app.Activity;

import org.json.JSONObject;

/** Cambiar de tienda y cerrar sesión pedidos desde el panel abierto en la app. */
final class PanelSession {
    interface Done {
        void ok(String accessUrl);
        void fail(String message);
    }

    private interface Access {
        /** token vacío significa que la sesión ya no existe en el servidor. */
        void ready(String token);
    }

    private PanelSession() {}

    /** Pide un acceso vigente antes de operar, igual que al abrir la app. */
    private static void access(final Activity a, ApiClient api, final SecureTokenStore store, final Access next, final Done done) {
        SecureTokenStore.Session session = store.loadSession();
        if (!session.hasRefresh()) {
            next.ready(session.hasAccess() ? session.accessToken : "");
            return;
        }
        MobileSessionCoordinator.refresh(a, api, store, new MobileSessionCoordinator.RefreshCallback() {
            @Override public void onSuccess(String token) { a.runOnUiThread(() -> next.ready(token)); }
            @Override public void onAuthRequired() { a.runOnUiThread(() -> next.ready("")); }
            @Override public void onTemporaryFailure() { a.runOnUiThread(() -> done.fail("No pudimos conectar. Revisa tu conexión.")); }
        });
    }

    static void switchStore(final Activity a, final ApiClient api, final long storeId, final Done done) {
        final SecureTokenStore store = new SecureTokenStore(a);
        access(a, api, store, token -> {
            if (token.isEmpty()) {
                done.fail("Tu sesión terminó. Cierra la app y vuelve a entrar.");
                return;
            }
            JSONObject body = new JSONObject();
            try {
                body.put("storeId", storeId);
                body.put("deviceId", MobilePushRegistration.deviceId(a));
            } catch (Exception ignored) {}
            api.post("/auth/switch-store", token, body, new ApiClient.Callback() {
                @Override public void onSuccess(final JSONObject json) {
                    a.runOnUiThread(() -> {
                        final String next;
                        try {
                            MobilePushRegistration.invalidateRegistration(a, token);
                            next = MobileSessionCoordinator.persistAuthResponse(a, store, json);
                        } catch (Exception error) {
                            done.fail("No se pudo guardar la sesión de la tienda.");
                            return;
                        }
                        PushRegistrationCoordinator.ensureRegistered(a, next, null);
                        api.get("/mobile/panel-access", next, new ApiClient.Callback() {
                            @Override public void onSuccess(final JSONObject access) {
                                a.runOnUiThread(() -> {
                                    String url = access.optString("url", "").trim();
                                    if (url.startsWith("https://")) done.ok(url);
                                    else done.fail("Cierra y vuelve a abrir la app para entrar a la tienda.");
                                });
                            }
                            @Override public void onError(ApiClient.ApiException error) {
                                a.runOnUiThread(() -> done.fail("Cierra y vuelve a abrir la app para entrar a la tienda."));
                            }
                        });
                    });
                }

                @Override public void onError(final ApiClient.ApiException error) {
                    a.runOnUiThread(() -> done.fail(error.status == 0 ? "No pudimos conectar. Revisa tu conexión." : error.getMessage()));
                }
            });
        }, done);
    }

    /** Pide un acceso nuevo al panel cuando la web lo perdió; si ya no hay sesión, avisa. */
    static void reopen(final Activity a, final ApiClient api, final Done done, final Runnable signedOut) {
        final SecureTokenStore store = new SecureTokenStore(a);
        access(a, api, store, token -> {
            if (token.isEmpty()) {
                signedOut.run();
                return;
            }
            api.get("/mobile/panel-access", token, new ApiClient.Callback() {
                @Override public void onSuccess(final JSONObject json) {
                    a.runOnUiThread(() -> {
                        String url = json.optString("url", "").trim();
                        if (url.startsWith("https://")) done.ok(url);
                        else done.fail("Cierra y vuelve a abrir la app.");
                    });
                }
                @Override public void onError(final ApiClient.ApiException error) {
                    a.runOnUiThread(() -> {
                        if (error.status == 401 || error.status == 403) signedOut.run();
                        else done.fail("No pudimos conectar. Revisa tu conexión.");
                    });
                }
            });
        }, done);
    }

    static void logout(final Activity a, final ApiClient api, final Done done) {
        final SecureTokenStore store = new SecureTokenStore(a);
        access(a, api, store, token -> MobileSessionCoordinator.logout(a, api, store, token, success -> a.runOnUiThread(() -> {
            if (success) done.ok("");
            else done.fail("No se pudo cerrar la sesión. Inténtalo nuevamente.");
        })), done);
    }
}
