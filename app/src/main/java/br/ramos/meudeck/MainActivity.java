package br.ramos.meudeck;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.webkit.ProfileStore;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {
    static final String FECHAR = "br.ramos.meudeck.FECHAR";
    private static final int BARRA_DP = 52;
    private static final int CHEIO = ViewGroup.LayoutParams.MATCH_PARENT;

    private final Map<String, WebView> jogos = new HashMap<>();
    private FrameLayout area;      // onde ficam os jogos
    private WebView barra;         // a barra e os painéis (assets/index.html)
    private SharedPreferences dados;
    private String atual = "";
    private ValueCallback<Uri[]> esperandoArquivo;

    /** Um jogo que continua "visível" para o site mesmo com o app minimizado, para não pausar. */
    private static class JogoView extends WebView {
        JogoView(Context c) { super(c); }
        @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(View.VISIBLE); }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (FECHAR.equals(getIntent().getAction())) { fecharTudo(); return; }
        dados = getSharedPreferences("meudeck", MODE_PRIVATE);
        apagarPerfisRemovidos();

        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Color.parseColor("#12131A"));
        area = new FrameLayout(this);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(CHEIO, CHEIO);
        p.topMargin = dp(BARRA_DP);
        raiz.addView(area, p);

        barra = new WebView(this);
        barra.setBackgroundColor(Color.TRANSPARENT);
        barra.getSettings().setJavaScriptEnabled(true);
        barra.getSettings().setTextZoom(100);
        barra.setOverScrollMode(View.OVER_SCROLL_NEVER);
        barra.addJavascriptInterface(new Ponte(), "Nativo");
        barra.setWebViewClient(new WebViewClient() {   // a barra nunca sai da tela do app
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) { recreate(); return true; }
        });
        barra.setWebChromeClient(new Cliente(null));
        raiz.addView(barra, new FrameLayout.LayoutParams(CHEIO, dp(BARRA_DP)));

        raiz.setOnApplyWindowInsetsListener((v, i) -> {   // desvia do relógio, dos botões e do teclado
            if (Build.VERSION.SDK_INT >= 30) {
                Insets s = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(s.left, s.top, s.right, s.bottom);
                return WindowInsets.CONSUMED;
            }
            v.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(), i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
            return i.consumeSystemWindowInsets();
        });
        setContentView(raiz);
        barra.loadUrl("file:///android_asset/index.html");

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
            avisar("Atualize o \"Android System WebView\" na Play Store: sem isso não dá para usar mais de uma conta");
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        if (segundoPlano()) startForegroundService(new Intent(this, Ligado.class));
        procurarAtualizacao(false);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (FECHAR.equals(i.getAction())) fecharTudo();
    }

    @Override public void onBackPressed() {
        WebView j = jogos.get(atual);
        if (barra.getLayoutParams().height == CHEIO) js("fecharPaineis()");
        else if (j != null && j.canGoBack()) j.goBack();
        else moveTaskToBack(true);   // minimiza em vez de fechar os jogos
    }

    @Override protected void onDestroy() {
        for (WebView j : jogos.values()) j.destroy();
        jogos.clear();
        if (barra != null) barra.destroy();
        if (isFinishing()) stopService(new Intent(this, Ligado.class));
        super.onDestroy();
    }

    private void fecharTudo() {
        stopService(new Intent(this, Ligado.class));
        finishAndRemoveTask();
    }

    // ---------- jogos ----------

    @SuppressLint("SetJavaScriptEnabled")
    private void ligar(String id, String url) {
        if (jogos.containsKey(id) || !web(url)) return;
        WebView j = new JogoView(this);
        usarPerfil(j, id);
        WebSettings s = j.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        j.setBackgroundColor(Color.parseColor("#12131A"));
        j.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        j.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return !web(r.getUrl().toString()); }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                desligar(id);
                js("caiu(" + JSONObject.quote(id) + ")");
                return true;
            }
        });
        j.setWebChromeClient(new Cliente(id));
        jogos.put(id, j);
        area.addView(j, new FrameLayout.LayoutParams(CHEIO, CHEIO));
        j.loadUrl(url);
        arrumar();
    }

    private void desligar(String id) {
        WebView j = jogos.remove(id);
        if (j == null) return;
        area.removeView(j);
        j.destroy();
    }

    /** O jogo escolhido fica na tela; os outros ficam fora dela, mas continuam rodando. */
    private void arrumar() {
        for (Map.Entry<String, WebView> e : jogos.entrySet()) {
            boolean este = e.getKey().equals(atual);
            e.getValue().setTranslationX(este ? 0 : 100000);
            if (este) e.getValue().requestFocus();
        }
    }

    /** Cada conta tem um perfil próprio, ou seja, um login separado. */
    private void usarPerfil(WebView v, String id) {
        if (id != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) WebViewCompat.setProfile(v, id);
    }

    /** Um perfil só pode ser apagado antes de ser usado, por isso isso acontece na abertura seguinte. */
    private void apagarPerfisRemovidos() {
        Set<String> lista = dados.getStringSet("apagar", new HashSet<>());
        if (lista.isEmpty() || !WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return;
        Set<String> restam = new HashSet<>();
        for (String id : lista) {
            try { ProfileStore.getInstance().deleteProfile(id); } catch (RuntimeException e) { restam.add(id); }
        }
        dados.edit().putStringSet("apagar", restam).apply();
    }

    private class Cliente extends WebChromeClient {
        private final String id;
        Cliente(String id) { this.id = id; }

        /** Aba nova pedida pelo jogo (votação, links): abre no navegador do celular. */
        @Override public boolean onCreateWindow(WebView v, boolean dialogo, boolean toque, Message msg) {
            if (id == null) return false;
            WebView ponte = new WebView(MainActivity.this);
            usarPerfil(ponte, id);
            ponte.getSettings().setJavaScriptEnabled(true);
            ponte.setWebViewClient(new WebViewClient() {
                private boolean feito;
                @Override public boolean shouldOverrideUrlLoading(WebView p, WebResourceRequest r) {
                    String url = r.getUrl().toString();
                    if (!feito && web(url)) {
                        feito = true;
                        abrirFora(url);
                        area.post(p::destroy);
                    }
                    return true;
                }
            });
            ((WebView.WebViewTransport) msg.obj).setWebView(ponte);
            msg.sendToTarget();
            return true;
        }

        @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
            if (esperandoArquivo != null) esperandoArquivo.onReceiveValue(null);
            esperandoArquivo = cb;
            try {
                startActivityForResult(p.createIntent(), 7);
                return true;
            } catch (RuntimeException e) {
                esperandoArquivo = null;
                return false;
            }
        }
    }

    @Override protected void onActivityResult(int pedido, int resultado, Intent i) {
        super.onActivityResult(pedido, resultado, i);
        if (pedido != 7 || esperandoArquivo == null) return;
        esperandoArquivo.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultado, i));
        esperandoArquivo = null;
    }

    // ---------- atualização ----------

    private void procurarAtualizacao(boolean pedida) {
        if (BuildConfig.REPO.isEmpty()) { if (pedida) avisar("Esta versão não procura atualizações"); return; }
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + BuildConfig.REPO + "/releases/latest").openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
                }
                int nova = Integer.parseInt(new JSONObject(o.toString("UTF-8")).getString("tag_name").replaceAll("\\D", ""));
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (nova > BuildConfig.VERSION_CODE) js("temAtualizacao()");
                    else if (pedida) avisar("Você já está na versão mais nova (" + BuildConfig.VERSION_NAME + ")");
                });
            } catch (Exception e) {
                if (pedida) runOnUiThread(() -> avisar("Não consegui procurar atualização agora"));
            }
        }).start();
    }

    // ---------- utilidades ----------

    private boolean segundoPlano() { return dados.getBoolean("segundoPlano", true); }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private static boolean web(String url) { return url != null && url.matches("(?i)^https?://.*"); }
    private void js(String codigo) { barra.evaluateJavascript(codigo, null); }
    private void avisar(String t) { Toast.makeText(this, t, Toast.LENGTH_LONG).show(); }
    private void abrirFora(String url) {
        if (!web(url)) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (RuntimeException e) { avisar("Não encontrei um navegador para abrir o link"); }
    }

    /** O que a barra (assets/index.html) pode pedir. Só ela tem acesso; os jogos não. */
    private class Ponte {
        private void ui(Runnable r) { runOnUiThread(() -> { if (!isDestroyed()) r.run(); }); }

        @JavascriptInterface public String ler(String k) { return dados.getString("js_" + k, null); }
        @JavascriptInterface public void gravar(String k, String v) { dados.edit().putString("js_" + k, v).apply(); }
        @JavascriptInterface public void ligar(String id, String url) { ui(() -> MainActivity.this.ligar(id, url)); }
        @JavascriptInterface public void mostrar(String id) { ui(() -> { atual = id; arrumar(); }); }
        @JavascriptInterface public void desligar(String id) { ui(() -> MainActivity.this.desligar(id)); }
        @JavascriptInterface public void recarregar(String id) { ui(() -> { if (jogos.containsKey(id)) jogos.get(id).reload(); }); }
        @JavascriptInterface public void silenciar(String id, boolean mudo) {
            ui(() -> {
                WebView j = jogos.get(id);
                if (j != null && WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(j, mudo);
            });
        }
        @JavascriptInterface public void esquecer(String id) {
            ui(() -> {
                Set<String> s = new HashSet<>(dados.getStringSet("apagar", new HashSet<>()));
                s.add(id);
                dados.edit().putStringSet("apagar", s).apply();
            });
        }
        /** Com um painel aberto a barra ocupa a tela toda; sem painel, só a faixa de cima. */
        @JavascriptInterface public void painel(boolean aberto) {
            ui(() -> {
                ViewGroup.LayoutParams p = barra.getLayoutParams();
                p.height = aberto ? CHEIO : dp(BARRA_DP);
                barra.setLayoutParams(p);
            });
        }
        @JavascriptInterface public boolean emSegundoPlano() { return segundoPlano(); }
        @JavascriptInterface public void trocarSegundoPlano() {
            ui(() -> {
                boolean novo = !segundoPlano();
                dados.edit().putBoolean("segundoPlano", novo).apply();
                Intent s = new Intent(MainActivity.this, Ligado.class);
                if (novo) startForegroundService(s); else stopService(s);
            });
        }
        @JavascriptInterface public void bateria() {
            ui(() -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        }
        @JavascriptInterface public void procurar() { ui(() -> procurarAtualizacao(true)); }
        @JavascriptInterface public void atualizar() { ui(() -> abrirFora("https://github.com/" + BuildConfig.REPO + "/releases/latest/download/MeuDeck.apk")); }
    }
}
