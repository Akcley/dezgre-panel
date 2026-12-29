package com.dezgre.mobile;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Ingreso: con correo o con un código generado en el panel. */
final class LoginScreen {
    interface Host {
        void onAuthenticated(JSONObject json);
        void onStoreChoice(String ticket, JSONArray stores);
        String errorText(ApiClient.ApiException error);
    }

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Activity a;
    private final ApiClient api;
    private final Host host;

    private LoginScreen(Activity a, ApiClient api, Host host) {
        this.a = a;
        this.api = api;
        this.host = host;
    }

    static View build(Activity activity, ApiClient api, String initialError, Host host) {
        return new LoginScreen(activity, api, host).view(initialError);
    }

    private int dp(float v) { return EntryUi.dp(a, v); }

    private static Space space(Activity a, int height) {
        Space s = new Space(a);
        s.setLayoutParams(new LinearLayout.LayoutParams(1, EntryUi.dp(a, height)));
        return s;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private View view(String initialError) {
        EntryUi.systemBars(a, true);
        a.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // Arriba negro y abajo blanco, para que nunca quede un hueco al deslizar.
        scroll.setBackgroundColor(EntryUi.INK);

        LinearLayout page = column();
        scroll.addView(page, new ScrollView.LayoutParams(MATCH, WRAP));

        // Cabecera
        LinearLayout hero = column();
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(dp(24), dp(40), dp(24), dp(30));
        ImageView logo = new ImageView(a);
        logo.setImageResource(R.drawable.ic_logo_mono);
        hero.addView(logo, new LinearLayout.LayoutParams(dp(74), dp(74)));
        hero.addView(space(a, 16));
        TextView brand = EntryUi.text(a, "DEZGRE", 12, EntryUi.FAINT, true);
        brand.setLetterSpacing(.34f);
        brand.setGravity(Gravity.CENTER);
        hero.addView(brand);
        hero.addView(space(a, 10));
        TextView title = EntryUi.text(a, "Accede a tu operación", 25, EntryUi.WHITE, true);
        title.setGravity(Gravity.CENTER);
        hero.addView(title);
        hero.addView(space(a, 7));
        TextView lead = EntryUi.text(a, "Tus ventas, pedidos y mensajes en el celular", 13, EntryUi.FAINT, false);
        lead.setGravity(Gravity.CENTER);
        hero.addView(lead);
        page.addView(hero, new LinearLayout.LayoutParams(MATCH, WRAP));

        // Hoja blanca
        LinearLayout sheet = column();
        sheet.setBackground(EntryUi.sheet(a));
        sheet.setPadding(dp(22), dp(20), dp(22), dp(18));
        page.addView(sheet, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        LinearLayout tabs = new LinearLayout(a);
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        FrameLayout tabsWrap = new FrameLayout(a);
        final View indicator = new View(a);
        indicator.setBackground(EntryUi.box(a, EntryUi.INK, Color.TRANSPARENT, 12));
        final TextView byMail = tab("Correo");
        final TextView byCode = tab("Con código");
        tabs.addView(byMail, new LinearLayout.LayoutParams(0, dp(40), 1f));
        tabs.addView(byCode, new LinearLayout.LayoutParams(0, dp(40), 1f));
        tabsWrap.setBackground(EntryUi.box(a, EntryUi.FIELD, Color.TRANSPARENT, 15));
        tabs.setBackgroundColor(Color.TRANSPARENT);
        FrameLayout.LayoutParams indicatorParams = new FrameLayout.LayoutParams(0, dp(40));
        indicatorParams.leftMargin = dp(4);
        indicatorParams.topMargin = dp(4);
        tabsWrap.addView(indicator, indicatorParams);
        tabsWrap.addView(tabs, new FrameLayout.LayoutParams(MATCH, WRAP));
        tabsWrap.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int half = (r - l - dp(8)) / 2;
            if (half > 0 && indicator.getLayoutParams().width != half) {
                indicator.getLayoutParams().width = half;
                indicator.setTranslationX(byCode.isSelected() ? half : 0);
                indicator.post(indicator::requestLayout);
            }
        });
        sheet.addView(tabsWrap, new LinearLayout.LayoutParams(MATCH, dp(48)));
        sheet.addView(space(a, 18));

        final LinearLayout mailPanel = mailPanel(initialError);
        final LinearLayout codePanel = codePanel();
        codePanel.setVisibility(View.GONE);
        sheet.addView(mailPanel, new LinearLayout.LayoutParams(MATCH, WRAP));
        sheet.addView(codePanel, new LinearLayout.LayoutParams(MATCH, WRAP));

        View.OnClickListener pick = v -> {
            boolean code = v == byCode;
            if (byCode.isSelected() == code) return;
            select(byMail, !code);
            select(byCode, code);
            indicator.animate().translationX(code ? indicator.getWidth() : 0).setDuration(220).start();
            View show = code ? codePanel : mailPanel;
            (code ? mailPanel : codePanel).setVisibility(View.GONE);
            show.setVisibility(View.VISIBLE);
            EntryUi.enter(show, 12, 0);
        };
        select(byMail, true);
        select(byCode, false);
        byMail.setOnClickListener(pick);
        byCode.setOnClickListener(pick);

        sheet.addView(new Space(a), new LinearLayout.LayoutParams(1, 0, 1f));
        sheet.addView(space(a, 22));
        sheet.addView(updateFooter(), new LinearLayout.LayoutParams(MATCH, WRAP));

        logo.setScaleX(.55f);
        logo.setScaleY(.55f);
        logo.setAlpha(0f);
        logo.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(520).setInterpolator(new OvershootInterpolator(1.6f)).start();
        EntryUi.enter(brand, 14, 100);
        EntryUi.enter(title, 16, 150);
        EntryUi.enter(lead, 18, 200);
        EntryUi.enter(sheet, 70, 140);
        return scroll;
    }

    private TextView tab(String label) {
        TextView t = EntryUi.text(a, label, 14, EntryUi.MUTED, true);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private static void select(TextView tab, boolean on) {
        tab.setSelected(on);
        tab.setTextColor(on ? EntryUi.WHITE : EntryUi.MUTED);
    }

    private EditText input(String hint, int type) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setHintTextColor(EntryUi.FAINT);
        e.setTextColor(EntryUi.INK);
        e.setTextSize(16);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setBackgroundColor(Color.TRANSPARENT);
        e.setPadding(dp(10), 0, dp(10), 0);
        return e;
    }

    /** Campo gris con icono; el borde se marca en negro mientras se escribe. */
    private LinearLayout field(int icon, EditText e) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(15), 0, dp(6), 0);
        row.setBackground(EntryUi.box(a, EntryUi.FIELD, Color.TRANSPARENT, 16));
        ImageView i = new ImageView(a);
        i.setImageResource(icon);
        row.addView(i, new LinearLayout.LayoutParams(dp(20), dp(20)));
        row.addView(e, new LinearLayout.LayoutParams(0, MATCH, 1f));
        e.setOnFocusChangeListener((v, focus) ->
                row.setBackground(EntryUi.box(a, focus ? EntryUi.WHITE : EntryUi.FIELD, focus ? EntryUi.INK : Color.TRANSPARENT, 16)));
        return row;
    }

    private TextView primary(String label) {
        TextView b = EntryUi.text(a, label, 15.5f, EntryUi.WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(EntryUi.box(a, EntryUi.INK, Color.TRANSPARENT, 16));
        b.setClickable(true);
        b.setFocusable(true);
        EntryUi.press(b);
        return b;
    }

    private TextView errorLine(String message) {
        TextView t = EntryUi.text(a, message == null ? "" : message, 13, EntryUi.DANGER, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(10));
        t.setVisibility(message == null ? View.GONE : View.VISIBLE);
        return t;
    }

    private static void show(TextView error, String message) {
        error.setText(message);
        error.setVisibility(View.VISIBLE);
    }

    private static void busy(TextView button, boolean busy, String idle) {
        button.setEnabled(!busy);
        button.setAlpha(busy ? .7f : 1f);
        button.setText(busy ? "Entrando…" : idle);
    }

    private void hideKeyboard() {
        View focus = a.getCurrentFocus();
        InputMethodManager keyboard = (InputMethodManager) a.getSystemService(Activity.INPUT_METHOD_SERVICE);
        if (focus != null && keyboard != null) keyboard.hideSoftInputFromWindow(focus.getWindowToken(), 0);
    }

    private LinearLayout mailPanel(String initialError) {
        LinearLayout panel = column();
        final EditText email = input("Correo electrónico", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        panel.addView(field(R.drawable.ic_mail, email), new LinearLayout.LayoutParams(MATCH, dp(56)));
        panel.addView(space(a, 12));

        final EditText password = input("Contraseña", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setImeOptions(EditorInfo.IME_ACTION_GO);
        password.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        LinearLayout row = field(R.drawable.ic_lock, password);
        final ImageView eye = new ImageView(a);
        eye.setImageResource(R.drawable.ic_eye);
        eye.setScaleType(ImageView.ScaleType.CENTER);
        eye.setContentDescription("Mostrar contraseña");
        eye.setClickable(true);
        eye.setFocusable(true);
        eye.setOnClickListener(new View.OnClickListener() {
            private boolean visible = false;
            @Override public void onClick(View v) {
                visible = !visible;
                password.setTransformationMethod(visible ? null : android.text.method.PasswordTransformationMethod.getInstance());
                password.setSelection(password.getText().length());
                eye.setImageResource(visible ? R.drawable.ic_eye_off : R.drawable.ic_eye);
                eye.setContentDescription(visible ? "Ocultar contraseña" : "Mostrar contraseña");
            }
        });
        row.addView(eye, new LinearLayout.LayoutParams(dp(48), dp(52)));
        panel.addView(row, new LinearLayout.LayoutParams(MATCH, dp(56)));

        TextView forgot = EntryUi.text(a, "¿Olvidaste tu contraseña?", 13, EntryUi.INK, true);
        forgot.setPadding(dp(8), dp(14), dp(2), dp(14));
        forgot.setClickable(true);
        forgot.setOnClickListener(v -> forgotDialog(email.getText().toString().trim()));
        LinearLayout.LayoutParams forgotParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        forgotParams.gravity = Gravity.END;
        panel.addView(forgot, forgotParams);

        final TextView error = errorLine(initialError);
        panel.addView(error, new LinearLayout.LayoutParams(MATCH, WRAP));
        final TextView submit = primary("Entrar");
        panel.addView(submit, new LinearLayout.LayoutParams(MATCH, dp(54)));

        submit.setOnClickListener(v -> {
            String emailValue = email.getText().toString().trim();
            String passwordValue = password.getText().toString();
            if (emailValue.isEmpty() || passwordValue.isEmpty()) {
                show(error, "Completa tu correo y contraseña.");
                return;
            }
            hideKeyboard();
            error.setVisibility(View.GONE);
            busy(submit, true, "Entrar");
            JSONObject body = new JSONObject();
            try {
                body.put("email", emailValue);
                body.put("password", passwordValue);
                body.put("deviceId", MobilePushRegistration.deviceId(a));
            } catch (Exception ignored) {}
            api.post("/auth/login", null, body, new ApiClient.Callback() {
                @Override public void onSuccess(final JSONObject json) {
                    a.runOnUiThread(() -> {
                        if (!json.optString("access_token", "").trim().isEmpty()) {
                            host.onAuthenticated(json);
                            return;
                        }
                        if (json.optBoolean("needs_store_selection", false)) {
                            String ticket = json.optString("selection_ticket", "");
                            JSONArray stores = json.optJSONArray("stores");
                            if (!ticket.isEmpty() && stores != null && stores.length() > 0) {
                                host.onStoreChoice(ticket, stores);
                                return;
                            }
                        }
                        busy(submit, false, "Entrar");
                        show(error, "No se pudo iniciar la sesión. Inténtalo nuevamente.");
                    });
                }

                @Override public void onError(final ApiClient.ApiException failure) {
                    a.runOnUiThread(() -> {
                        busy(submit, false, "Entrar");
                        show(error, host.errorText(failure));
                    });
                }
            });
        });
        password.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_GO) return false;
            submit.performClick();
            return true;
        });
        return panel;
    }

    private LinearLayout codePanel() {
        LinearLayout panel = column();
        TextView help = EntryUi.text(a, "En la computadora entra a DEZGRE, abre Mi cuenta, Sesiones, y toca «Código para la app».", 13, EntryUi.MUTED, false);
        help.setGravity(Gravity.CENTER);
        panel.addView(help, new LinearLayout.LayoutParams(MATCH, WRAP));
        panel.addView(space(a, 16));

        final EditText code = input("XXXX-XXXX", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setGravity(Gravity.CENTER);
        code.setTextSize(27);
        code.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        code.setLetterSpacing(.12f);
        code.setImeOptions(EditorInfo.IME_ACTION_GO);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(9)});
        code.setBackground(EntryUi.box(a, EntryUi.FIELD, Color.TRANSPARENT, 16));
        code.setOnFocusChangeListener((v, focus) ->
                code.setBackground(EntryUi.box(a, focus ? EntryUi.WHITE : EntryUi.FIELD, focus ? EntryUi.INK : Color.TRANSPARENT, 16)));
        panel.addView(code, new LinearLayout.LayoutParams(MATCH, dp(68)));
        panel.addView(space(a, 14));

        final TextView error = errorLine(null);
        panel.addView(error, new LinearLayout.LayoutParams(MATCH, WRAP));
        final TextView submit = primary("Entrar con código");
        panel.addView(submit, new LinearLayout.LayoutParams(MATCH, dp(54)));

        code.addTextChangedListener(new TextWatcher() {
            private boolean editing = false;
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (editing) return;
                String clean = s.toString().toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]", "");
                if (clean.length() > 8) clean = clean.substring(0, 8);
                String shown = clean.length() > 4 ? clean.substring(0, 4) + "-" + clean.substring(4) : clean;
                if (shown.equals(s.toString())) return;
                editing = true;
                s.replace(0, s.length(), shown);
                editing = false;
            }
        });

        submit.setOnClickListener(v -> {
            String value = code.getText().toString().replace("-", "");
            if (value.length() != 8) {
                show(error, "El código tiene 8 letras o números.");
                return;
            }
            hideKeyboard();
            error.setVisibility(View.GONE);
            busy(submit, true, "Entrar con código");
            JSONObject body = new JSONObject();
            try {
                body.put("code", value);
                body.put("deviceId", MobilePushRegistration.deviceId(a));
            } catch (Exception ignored) {}
            api.post("/auth/code", null, body, new ApiClient.Callback() {
                @Override public void onSuccess(final JSONObject json) {
                    a.runOnUiThread(() -> {
                        if (!json.optString("access_token", "").trim().isEmpty()) {
                            host.onAuthenticated(json);
                            return;
                        }
                        busy(submit, false, "Entrar con código");
                        show(error, "No se pudo iniciar la sesión. Inténtalo nuevamente.");
                    });
                }

                @Override public void onError(final ApiClient.ApiException failure) {
                    a.runOnUiThread(() -> {
                        busy(submit, false, "Entrar con código");
                        show(error, failure.status == 0 ? "No pudimos conectar. Revisa tu conexión." : failure.getMessage());
                    });
                }
            });
        });
        code.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_GO) return false;
            submit.performClick();
            return true;
        });
        return panel;
    }

    private void forgotDialog(String currentEmail) {
        final Dialog dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = column();
        box.setBackground(EntryUi.box(a, EntryUi.WHITE, Color.TRANSPARENT, 26));
        box.setPadding(dp(22), dp(24), dp(22), dp(16));
        box.addView(EntryUi.text(a, "Recupera tu contraseña", 20, EntryUi.INK, true));
        box.addView(space(a, 8));
        final TextView info = EntryUi.text(a, "Te enviaremos un enlace a tu correo para crear una contraseña nueva.", 13.5f, EntryUi.MUTED, false);
        box.addView(info);
        box.addView(space(a, 16));
        final EditText email = input("Correo electrónico", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setText(currentEmail);
        final LinearLayout row = field(R.drawable.ic_mail, email);
        box.addView(row, new LinearLayout.LayoutParams(MATCH, dp(56)));
        box.addView(space(a, 12));
        final TextView error = errorLine(null);
        box.addView(error, new LinearLayout.LayoutParams(MATCH, WRAP));
        final TextView send = primary("Enviar enlace");
        box.addView(send, new LinearLayout.LayoutParams(MATCH, dp(52)));
        final TextView close = EntryUi.text(a, "Cancelar", 14, EntryUi.MUTED, true);
        close.setGravity(Gravity.CENTER);
        close.setClickable(true);
        close.setOnClickListener(v -> dialog.dismiss());
        box.addView(close, new LinearLayout.LayoutParams(MATCH, dp(46)));

        send.setOnClickListener(v -> {
            String value = email.getText().toString().trim();
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(value).matches()) {
                show(error, "Escribe un correo válido.");
                return;
            }
            error.setVisibility(View.GONE);
            send.setEnabled(false);
            send.setAlpha(.7f);
            send.setText("Enviando…");
            JSONObject body = new JSONObject();
            try { body.put("email", value); } catch (Exception ignored) {}
            api.post("/auth/forgot-password", null, body, new ApiClient.Callback() {
                @Override public void onSuccess(final JSONObject json) {
                    a.runOnUiThread(() -> {
                        info.setText(json.optString("message", "Si el correo está registrado, te llegará un enlace."));
                        row.setVisibility(View.GONE);
                        send.setVisibility(View.GONE);
                        close.setText("Listo");
                        close.setTextColor(EntryUi.INK);
                    });
                }

                @Override public void onError(final ApiClient.ApiException failure) {
                    a.runOnUiThread(() -> {
                        send.setEnabled(true);
                        send.setAlpha(1f);
                        send.setText("Enviar enlace");
                        show(error, failure.status == 0 ? "No pudimos conectar. Revisa tu conexión." : failure.getMessage());
                    });
                }
            });
        });

        dialog.setContentView(box);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(a.getResources().getDisplayMetrics().widthPixels - dp(28), WRAP);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        EntryUi.enter(box, 30, 0);
    }

    /** Abajo del todo: versión instalada y actualización, sin necesidad de entrar. */
    private LinearLayout updateFooter() {
        LinearLayout footer = column();
        View line = new View(a);
        line.setBackgroundColor(EntryUi.LINE);
        footer.addView(line, new LinearLayout.LayoutParams(MATCH, dp(1)));
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final TextView status = EntryUi.text(a, "Versión " + AppUpdate.installedName(a), 12.5f, EntryUi.MUTED, false);
        row.addView(status, new LinearLayout.LayoutParams(0, WRAP, 1f));
        final TextView action = EntryUi.text(a, "Buscar actualización", 13, EntryUi.INK, true);
        action.setGravity(Gravity.CENTER);
        action.setBackground(EntryUi.box(a, EntryUi.WHITE, EntryUi.LINE, 13));
        action.setPadding(dp(14), dp(11), dp(14), dp(11));
        action.setClickable(true);
        EntryUi.press(action);
        row.addView(action, new LinearLayout.LayoutParams(WRAP, WRAP));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        rowParams.topMargin = dp(12);
        footer.addView(row, rowParams);

        final AppUpdate.Latest[] latest = {null};
        final AppUpdate.Result found = (value, failure) -> {
            action.setEnabled(true);
            latest[0] = value;
            if (value != null) {
                status.setText("Nueva versión " + value.version);
                status.setTextColor(EntryUi.INK);
                action.setText("Descargar");
                action.setTextColor(EntryUi.WHITE);
                action.setBackground(EntryUi.box(a, EntryUi.INK, Color.TRANSPARENT, 13));
                EntryUi.enter(action, 8, 0);
            } else {
                status.setText(failure != null ? failure : "Tienes la última versión (" + AppUpdate.installedName(a) + ")");
                action.setText("Buscar actualización");
            }
        };
        action.setOnClickListener(v -> {
            if (latest[0] != null) {
                AppUpdate.download(a, latest[0]);
                return;
            }
            action.setEnabled(false);
            action.setText("Revisando…");
            AppUpdate.check(a, api, found);
        });
        // Aviso solo si hay algo nuevo; el resto del tiempo no molesta.
        AppUpdate.check(a, api, (value, failure) -> { if (value != null) found.done(value, null); });
        return footer;
    }
}
