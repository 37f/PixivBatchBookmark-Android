package com.openai.pixivbatchbookmark;

import android.annotation.SuppressLint;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.method.ScrollingMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;
import org.json.JSONArray;
import android.text.Editable;
import android.text.TextWatcher;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Arrays;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends ComponentActivity {
    private static final String PIXIV_HOME = "https://www.pixiv.net/";
    private static final String PIXIV_LOGIN = "https://accounts.pixiv.net/login?lang=zh";
    private static final int MAX_BATCH_IDS = 10000;
    private static final int REQ_IMPORT_TXT = 1001;
    private static final int REQ_EXPORT_RESULTS = 1002;
    private static final int REQ_SAVE_LOG = 1003;
    private static final int PIXIV_WALLPAPER = 2;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private EditText input;
    private TextView detected;
    private TextView log;
    private TextView loginStatus;
    private TextView resultView;
    private ProgressBar progress;
    private RadioButton publicRadio;
    private RadioButton privateRadio;
    private Button startBtn;
    private Button pauseBtn;
    private Button stopBtn;
    private Button cancelCheckBtn;
    private FrameLayout root;
    private FrameLayout taskLayer;
    private View batchRootView;
    private StudioDesign design;
    private GalleryComposeHost studio;
    private OnBackPressedCallback accountBackCallback;
    private int lastInsetLeft = 0, lastInsetTop = 0, lastInsetRight = 0, lastInsetBottom = 0;
    private final JsBridge bridge = new JsBridge();
    private final ExecutorService bridgeIo = Executors.newSingleThreadExecutor();
    private WebView webView;
    private android.webkit.WebMessagePort taskPort;
    private PixivAccountPage account;
    private boolean clearingLogin;
    private boolean checkingAfterAccount;
    private String taskPortScript = "";

    private List<String> currentIds = new ArrayList<>();
    private int batchIndex = 0;
    private int ok = 0, converted = 0, skip = 0, invalid = 0, fail = 0, pendingCount = 0;
    private volatile boolean running = false;
    private volatile boolean batchQueueActive = false;
    private boolean checkingLogin = false;
    private boolean waitingForResult = false;
    private boolean paused = false;
    private boolean wallpaperOnly = false;
    private final BatchGate gate = new BatchGate(new java.security.SecureRandom().nextLong() & 0x3fffffffffffffffL);
    private final List<View> editControls = new ArrayList<>();
    private final StringBuilder resultRows = new StringBuilder();
    private volatile long taskToken;
    private String taskKind = "", taskId = "", taskScript = "";
    private boolean batchPrivate;
    private boolean batchRemove;
    private String batchCsrf = "";
    private Runnable taskTimeout;
    private final ExecutorService fileIo = Executors.newSingleThreadExecutor();
    private final ExecutorService stateIo = Executors.newSingleThreadExecutor();
    private final Object taskLock = new Object();
    private final Set<String> pendingMutations = new LinkedHashSet<>();
    private final Set<String> reportedIds = new LinkedHashSet<>();
    private volatile RecoveryStore.Snapshot latestSnapshot;
    private RecoveryStore.Owner storageOwner;
    private String fileLease = "", pendingExportId = "";
    private int pendingFileRequest;
    private long pageGeneration;
    private RecoveryStore recovery;
    private boolean restoringState = true, fileBusy = false;
    private volatile boolean activityAlive = true;
    private Runnable snapshotTask;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            pendingExportId = savedInstanceState.getString("export_operation", "");
            pendingFileRequest = savedInstanceState.getInt("file_request", 0);
        }
        root = new FrameLayout(this);
        design = new StudioDesign(this);
        design.apply(root, "page");
        setContentView(root);
        batchRootView = buildBatchView();
        studio = new GalleryComposeHost(this, batchRootView, new StudioUi.Actions() {
            @Override public void login() { showWeb(PIXIV_LOGIN); }
            @Override public void checkLogin() { startLoginCheck(); }
            @Override public void cancelLoginCheck() { cancelLoginCheckByUser(); }
            @Override public void clearLogin() { clearLoginSession(); }
            @Override public void openPixiv() { showWeb(PIXIV_HOME); }
            @Override public void proxy() { openProxySettings(); }
            @Override public void immersionChanged(boolean value) {
                wallpaperOnly = value;
                scheduleSnapshot();
            }
            @Override public void themeChanged(boolean isDark, int artColorArgb) {
                applySystemTheme(isDark, artColorArgb);
            }
        });
        root.addView(studio.getView(), new FrameLayout.LayoutParams(-1, -1));
        if (savedInstanceState != null) studio.restoreTab(savedInstanceState.getInt("studio_tab", 0));

        // Base fallback back callback (registered BEFORE Compose BackHandlers so overlays intercept first in LIFO order)
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (running && studio.isBatchTab()) {
                    new AlertDialog.Builder(MainActivity.this).setTitle("停止当前任务？")
                            .setMessage("已经发出的操作需要核对。")
                            .setNegativeButton("继续处理", null)
                            .setPositiveButton("停止任务", (dialog, which) -> stopBatch(userStopReason()))
                            .show();
                    return;
                }
                if (studio.back()) return;
                if (running) { studio.batch(); return; }
                if (checkingLogin) { cancelLoginCheckByUser(); return; }
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
                setEnabled(true);
            }
        });

        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(android.view.WindowInsets.Type.ime());
                lastInsetLeft = bars.left;
                lastInsetTop = bars.top;
                lastInsetRight = bars.right;
                lastInsetBottom = Math.max(bars.bottom, ime.bottom);
                applyNativeViewInsets();
                studio.keyboard(insets.isVisible(android.view.WindowInsets.Type.ime()));
                return insets;
            });
        }

        try {
            recovery = new RecoveryStore(new File(getFilesDir(), "task-recovery"));
            storageOwner = recovery.claimOwner(); // Take over before restoring; old commits are now stale.
        }
        catch (Exception e) { appendLog("恢复文件不可用：" + e.getMessage()); }
        try {
            taskPortScript = readAsset("task-port.js");
            taskScript = readAsset("pixiv-task.js");
        } catch (Exception e) {
            appendLog("无法加载收藏程序：" + e.getMessage());
        }

        taskLayer = new FrameLayout(this);
        taskLayer.setVisibility(View.INVISIBLE);
        root.addView(taskLayer, new FrameLayout.LayoutParams(-1, -1));
        appendLog("Pixiv 艺术馆已启动。");
        setEditingEnabled(false);
        startBtn.setEnabled(false);
        restoreState();
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { scheduleSnapshot(); }
        });
    }

    private boolean ownsPage(WebView view, long generation) {
        return activityAlive && view == webView && pageGeneration == generation
                && (recovery == null || recovery.isOwner(storageOwner));
    }

    @SuppressLint("SetJavaScriptEnabled")
    private WebView createWebView(final long generation) {
        WebView created = new WebView(this);
        webView = created;
        pageGeneration = generation;
        WebSettings settings = created.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(created, false);
        created.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                Uri url = request.getUrl();
                if ("https".equals(url.getScheme()) && "www.pixiv.net".equals(url.getEncodedAuthority())) return false;
                if (ownsPage(view, generation) && operationActive()) {
                    if (checkingLogin) stopLoginCheck("Pixiv 会话需要重新登录。");
                    else if (running) stopBatch("Pixiv 会话需要重新登录。");
                }
                return true;
            }

            @Override public void onPageFinished(WebView view, String url) {
                if (!ownsPage(view, generation) || !operationActive() || batchQueueActive || !gate.isActive(generation)) return;
                if (url != null && url.equals(view.getUrl()) && gate.pageReady(generation, url)) {
                    armTimeout(taskToken);
                    connectTaskPort(view, generation);
                }
            }

            @Override public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (ownsPage(view, generation) && batchQueueActive)
                    stopBatch("任务页面发生跳转，已停止；请核对已提交作品。");
            }

            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (ownsPage(view, generation) && operationActive() && request.isForMainFrame()
                        && (batchQueueActive || gate.acceptsPageError(generation, request.getUrl().toString()))
                        && request.getUrl().toString().equals(view.getUrl())) {
                    String reason = "网页加载失败：" + error.getDescription() + "。请检查网络或 VPN。";
                    if (checkingLogin) stopLoginCheck(reason); else stopBatch(reason);
                }
            }
        });
        return created;
    }

    private void replaceWebView(long generation) {
        closeTaskPort();
        if (webView != null) {
            taskLayer.removeView(webView);
            webView.stopLoading();
            webView.destroy();
        }
        taskLayer.addView(createWebView(generation), new FrameLayout.LayoutParams(-1, -1));
    }

    private String readAsset(String name) throws java.io.IOException {
        try (InputStream stream = getAssets().open(name);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = stream.read(buffer)) != -1) bytes.write(buffer, 0, count);
            return bytes.toString("UTF-8");
        }
    }

    private void connectTaskPort(WebView view, long generation) {
        String nonce = java.util.UUID.randomUUID().toString();
        String start = taskPortScript + "\nconnectPixivTask(" + JSONObject.quote(nonce) + ",function(){\n"
                + taskScript + "\nPixivBatchTask.run(" + JSONObject.quote(taskKind) + ","
                + JSONObject.quote(Long.toString(generation)) + "," + JSONObject.quote(taskId) + ","
                + batchPrivate + "," + JSONObject.quote(batchCsrf) + ");"
                + (paused ? "PixivBatchTask.pause();" : "") + "});";
        view.evaluateJavascript(start, result -> {
            if (!"true".equals(result) || !ownsPage(view, generation) || !gate.isActive(generation)) return;
            android.webkit.WebMessagePort[] ports = view.createWebMessageChannel();
            android.webkit.WebMessagePort local = ports[0];
            taskPort = local;
            local.setWebMessageCallback(new android.webkit.WebMessagePort.WebMessageCallback() {
                @Override public void onMessage(android.webkit.WebMessagePort port, android.webkit.WebMessage message) {
                    if (taskPort == local && ownsPage(view, generation)) receiveTaskMessage(local, message.getData());
                }
            });
            view.postWebMessage(new android.webkit.WebMessage(nonce, new android.webkit.WebMessagePort[]{ports[1]}),
                    Uri.parse("https://www.pixiv.net"));
        });
    }

    private void receiveTaskMessage(android.webkit.WebMessagePort port, String body) {
        if (body == null || body.length() > 64 * 1024) return;
        try {
            JSONObject message = new JSONObject(body);
            JSONArray args = message.getJSONArray("args");
            String token = args.getString(0);
            switch (message.getString("type")) {
                case "result":
                    bridge.result(token, args.getString(1), args.getString(2), args.getString(3));
                    break;
                case "event":
                    bridge.event(token, args.getString(1), args.getString(2));
                    break;
                case "submitted":
                    long serial = message.getLong("sequence");
                    String ids = args.getString(1);
                    bridgeIo.execute(() -> {
                        boolean accepted = bridge.submitted(token, ids);
                        handler.post(() -> {
                            if (port != taskPort || !activityAlive) return;
                            try {
                                String reply = new JSONObject().put("sequence", serial).put("ok", accepted).toString();
                                port.postMessage(new android.webkit.WebMessage(reply));
                            } catch (Exception ignored) {}
                        });
                    });
                    break;
                default:
                    break;
            }
        } catch (org.json.JSONException ignored) {}
    }

    private void closeTaskPort() {
        if (taskPort == null) return;
        taskPort.close();
        taskPort = null;
    }

    private View buildBatchView() {
        FrameLayout container = new FrameLayout(this);

        ScrollView scroller = new ScrollView(this);
        scroller.setFillViewport(true);
        scroller.setVerticalScrollBarEnabled(false);

        LinearLayout page = design.page();
        page.setPadding(dp(20), dp(18), dp(20), dp(112));
        design.apply(page, "tool-page");
        scroller.addView(page);

        TextView largeTitle = design.text("批量收藏", 32, "heading", false);
        design.add(page, largeTitle, 4);
        LinearLayout loginRow = new LinearLayout(this);
        loginRow.setOrientation(LinearLayout.HORIZONTAL);
        loginRow.setGravity(Gravity.CENTER_VERTICAL);
        loginStatus = design.text("会话待检查", 13, "muted", false);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(0, -2, 1f);
        loginRow.addView(loginStatus, statusLp);
        cancelCheckBtn = button("中断检查");
        design.apply(cancelCheckBtn, "danger");
        cancelCheckBtn.setVisibility(View.GONE);
        cancelCheckBtn.setOnClickListener(v -> cancelLoginCheckByUser());
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(-2, -2);
        cancelLp.leftMargin = dp(8);
        loginRow.addView(cancelCheckBtn, cancelLp);
        design.add(page, loginRow, 6);

        // Step 1: 作品输入
        LinearLayout editor = section(page, "1 · 作品输入");
        input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(5);
        input.setMaxLines(8);
        input.setTextSize(15);
        input.setHint("粘贴 Pixiv 作品链接或 ID（自动忽略画师/用户 ID）");
        input.setPadding(dp(12), dp(12), dp(12), dp(12));
        design.apply(input, "field");
        design.add(editor, input, 10);

        Button paste = button("粘贴");
        Button parse = design.button("解析 ID", true, null);
        LinearLayout parseRow = new LinearLayout(this);
        design.split(parseRow, new View[]{paste, parse}, 10);
        design.add(editor, parseRow, 10);

        Button importTxt = button("导入 TXT");
        Button clear = button("清空");
        LinearLayout importRow = new LinearLayout(this);
        design.split(importRow, new View[]{importTxt, clear}, 10);
        design.add(editor, importRow, 8);

        // Step 2: 确认范围
        LinearLayout scopeCard = section(page, "2 · 确认范围");
        detected = design.text("已识别：0 个作品", 14, "accent", true);
        design.add(scopeCard, detected, 8);
        RadioGroup scopes = new RadioGroup(this);
        scopes.setOrientation(LinearLayout.HORIZONTAL);
        publicRadio = scope("公开收藏");
        privateRadio = scope("私密收藏");
        scopes.addView(publicRadio);
        scopes.addView(privateRadio);
        scopes.check(publicRadio.getId());
        scopes.setOnCheckedChangeListener((group, checkedId) -> scheduleSnapshot());
        design.add(scopeCard, scopes, 6);

        // Step 3: 执行控制（运行中保持进度、暂停/继续、停止在同一易触达区域）
        LinearLayout queue = section(page, "3 · 执行任务");
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setContentDescription("批量任务进度");
        design.apply(progress, "progress");
        design.add(queue, progress, 8);

        startBtn = design.button("开始批量收藏", true, null);
        pauseBtn = button("暂停");
        stopBtn = button("停止");
        pauseBtn.setEnabled(false);
        stopBtn.setEnabled(false);
        design.apply(stopBtn, "danger");

        design.add(queue, startBtn, 12);
        LinearLayout commands = new LinearLayout(this);
        design.split(commands, new View[]{pauseBtn, stopBtn}, 10);
        design.add(queue, commands, 8);

        Button remove = button("批量取消收藏");
        design.apply(remove, "danger");
        design.add(queue, remove, 8);

        // Step 4: 结果与日志
        LinearLayout results = section(page, "4 · 任务结果与日志");
        resultView = output("暂无结果");
        design.add(results, resultView, 10);
        Button export = button("导出结果");
        Button exportLog = button("保存日志");
        LinearLayout exports = new LinearLayout(this);
        design.split(exports, new View[]{export, exportLog}, 10);
        design.add(results, exports, 10);

        design.add(results, design.text("处理日志", 14, "muted", true), 14);
        log = output("");
        design.add(results, log, 6);

        java.util.Collections.addAll(editControls, input, paste, parse, importTxt, clear, publicRadio, privateRadio, remove);
        paste.setOnClickListener(v -> pasteClipboard());
        parse.setOnClickListener(v -> parseIds(true));
        importTxt.setOnClickListener(v -> openTextImport());
        clear.setOnClickListener(v -> {
            input.setText("");
            currentIds.clear();
            detected.setText("已识别：0 个作品");
            resultRows.setLength(0);
            resultView.setText("暂无结果");
            scheduleSnapshot();
        });
        startBtn.setOnClickListener(v -> startBatch(false));
        remove.setOnClickListener(v -> confirmRemoveBatch());
        pauseBtn.setOnClickListener(v -> togglePause());
        stopBtn.setOnClickListener(v -> stopBatch(userStopReason()));
        export.setOnClickListener(v -> exportResults());
        exportLog.setOnClickListener(v -> saveLog());

        container.addView(scroller, new FrameLayout.LayoutParams(-1, -1));

        // Collapsing scroll-edge compact header matching Home & Settings
        LinearLayout compactBar = new LinearLayout(this);
        compactBar.setOrientation(LinearLayout.VERTICAL);
        compactBar.setAlpha(0f);
        compactBar.setVisibility(View.INVISIBLE);
        design.apply(compactBar, "topbar-glass");
        TextView compactTitle = design.text("批量收藏", 17, "heading", false);
        compactTitle.setPadding(dp(20), dp(12), dp(20), dp(11));
        compactBar.addView(compactTitle, new LinearLayout.LayoutParams(-1, -2));
        View edgeLine = new View(this);
        design.apply(edgeLine, "line");
        compactBar.addView(edgeLine, new LinearLayout.LayoutParams(-1, dp(1)));
        container.addView(compactBar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        final float threshold = design.dpf(48f);
        scroller.getViewTreeObserver().addOnScrollChangedListener(() -> {
            float t = Math.max(0f, Math.min(1f, scroller.getScrollY() / threshold));
            largeTitle.setAlpha(Math.max(0f, 1f - t * 1.15f));
            compactBar.setAlpha(t);
            compactBar.setVisibility(t > 0.02f ? View.VISIBLE : View.INVISIBLE);
        });

        return container;
    }

    private LinearLayout section(LinearLayout parent, String name) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(14), dp(14), dp(14));
        design.apply(panel, "surface");
        design.add(panel, design.text(name, 18, "text", true), 0);
        design.add(parent, panel, 18);
        return panel;
    }

    private RadioButton scope(String label) {
        RadioButton radio = new RadioButton(this);
        radio.setId(View.generateViewId());
        radio.setText(label);
        radio.setMinHeight(dp(48));
        design.apply(radio, "radio");
        return radio;
    }

    private TextView output(String text) {
        TextView view = design.text(text, 13, "mono", false);
        view.setTextIsSelectable(true);
        view.setMovementMethod(new ScrollingMovementMethod());
        view.setPadding(dp(10), dp(10), dp(10), dp(10));
        view.setMinHeight(dp(76));
        view.setMaxHeight(dp(184));
        return view;
    }

    private boolean operationActive() {
        return running || checkingLogin || restoringState || clearingLogin;
    }

    private void pasteClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) {
            toast("剪贴板没有文字");
            return;
        }
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return;
        CharSequence s = clip.getItemAt(0).coerceToText(this);
        input.setText(s == null ? "" : s.toString());
        input.setSelection(input.length());
        parseIds(false);
    }

    private void parseIds(boolean showToast) {
        currentIds = PixivIdParser.extract(input.getText().toString());
        detected.setText(String.format(Locale.CHINA, "已识别：%d 个作品%s", currentIds.size(), currentIds.isEmpty() ? "" : "（已自动去重）"));
        if (!currentIds.isEmpty()) {
            appendLog("解析完成：" + currentIds.size() + " 个作品 ID。\n" + joinPreview(currentIds));
        } else if (showToast) {
            toast("没有识别到作品 ID；画师/用户 ID 不会作为作品收藏");
        }
        hideKeyboard();
        scheduleSnapshot();
    }

    /** Stages a confirmed wallpaper result in the existing bookmark queue. Call on the UI thread. */
    public boolean stageWallpaperBookmark(String artworkId) {
        if (!activityAlive || input == null || operationActive() || fileBusy ||
                artworkId == null || !artworkId.matches("[1-9][0-9]{4,11}")) return false;
        List<String> staged = PixivIdParser.extract(input.getText().toString());
        if (!staged.contains(artworkId)) {
            if (staged.size() >= MAX_BATCH_IDS) return false;
            if (input.length() > 0) input.append("\n");
            input.append(PIXIV_HOME + "artworks/" + artworkId);
        }
        parseIds(false);
        return true;
    }

    private String joinPreview(List<String> ids) {
        StringBuilder sb = new StringBuilder();
        int n = Math.min(ids.size(), 20);
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(", ");
            sb.append(ids.get(i));
        }
        if (ids.size() > n) sb.append(" …");
        return sb.toString();
    }

    private void confirmRemoveBatch() {
        if (operationActive()) return;
        parseIds(false);
        if (currentIds.isEmpty()) {
            toast("请先输入作品 ID 或包含作品 ID 的文字");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("批量取消收藏")
                .setMessage("将检查列表中的 " + currentIds.size()
                        + " 个作品，并取消已有的公开或私密收藏，未收藏的作品会跳过。\n\n取消收藏也会删除其收藏标签和备注。")
                .setNegativeButton("返回", null)
                .setPositiveButton("确认取消收藏", (dialog, which) -> startBatch(true))
                .show();
    }

    private void startBatch(boolean remove) {
        if (operationActive() || fileBusy) return;
        if (recovery == null) { toast("恢复文件不可用，无法安全开始任务"); return; }
        if (taskScript.isEmpty() || taskPortScript.isEmpty()) {
            toast("收藏程序未加载，请重新安装");
            return;
        }
        parseIds(false);
        if (currentIds.isEmpty()) {
            toast("请先输入作品 ID 或包含作品 ID 的文字");
            return;
        }
        if (currentIds.size() > MAX_BATCH_IDS) { toast("单次最多 10000 个作品，请拆分列表"); return; }
        running = true;
        reportedIds.clear();
        pendingCount = 0;
        synchronized (taskLock) { pendingMutations.clear(); }
        checkingLogin = false;
        batchRemove = remove;
        batchPrivate = privateRadio.isChecked();
        batchCsrf = "";
        paused = false;
        waitingForResult = false;
        setEditingEnabled(false);
        batchIndex = 0;
        ok = 0;
        converted = 0;
        skip = 0;
        invalid = 0;
        fail = 0;
        resultRows.setLength(0);
        resultRows.append("作品 ID\t结果\t说明\n");
        resultView.setText(resultRows.toString());
        startBtn.setEnabled(false);
        pauseBtn.setText("暂停");
        pauseBtn.setEnabled(true);
        stopBtn.setEnabled(true);
        progress.setProgress(0);
        setLoginStatus("登录状态：正在检查…");
        appendLog("正在检查 Pixiv 登录会话并取得收藏安全令牌…");
        beginTask("login", currentIds.get(0), PIXIV_HOME);
        persistState();
    }

    private void setCheckingLoginState(boolean active) {
        checkingLogin = active;
        if (cancelCheckBtn != null) {
            cancelCheckBtn.setVisibility(active ? View.VISIBLE : View.GONE);
        }
        if (studio != null) {
            studio.checkingLogin(active);
        }
    }

    private void startLoginCheck() {
        if (operationActive() || fileBusy) return;
        if (taskScript.isEmpty() || taskPortScript.isEmpty()) {
            toast("登录检查程序未加载，请重新安装");
            return;
        }
        setCheckingLoginState(true);
        setEditingEnabled(false);
        setLoginStatus("登录状态：检查中…");
        appendLog("正在检查 Pixiv 登录会话…");
        beginTask("check", "0", PIXIV_HOME);
    }

    private void cancelLoginCheckByUser() {
        if (!checkingLogin) return;
        stopLoginCheck("已手动中断登录检查。", "登录状态：已中断检查");
        toast("已中断登录检查");
    }

    private void stopLoginCheck(String reason) {
        stopLoginCheck(reason, "登录状态：未登录或检查失败");
    }

    private void stopLoginCheck(String reason, String statusText) {
        setCheckingLoginState(false);
        waitingForResult = false;
        cancelPending();
        setEditingEnabled(true);
        setLoginStatus(statusText);
        appendLog(reason);
        persistState();
    }

    private void processNext() {
        if (!running || paused || batchQueueActive || batchCsrf.isEmpty()) return;
        taskKind = batchRemove ? "unbookmark" : "bookmark";
        taskId = "*";
        taskToken = gate.begin(taskKind, taskId, PIXIV_HOME);
        gate.pageReady(taskToken, PIXIV_HOME);
        batchQueueActive = true;
        waitingForResult = true;
        persistState();
        armTimeout(taskToken);
        // Login has already verified this top-level page; no artwork navigation or reinjection.
        String script = "PixivBatchTask.startBatch(" + JSONObject.quote(taskKind) + ","
                + JSONObject.quote(Long.toString(taskToken)) + "," + new JSONArray(currentIds).toString()
                + "," + batchPrivate + "," + JSONObject.quote(batchCsrf) + ");";
        final long queueToken = taskToken;
        webView.evaluateJavascript(script, accepted -> {
            if (taskToken == queueToken && gate.shouldRejectQueueStart(queueToken, running, batchQueueActive, accepted))
                stopBatch("网页拒绝启动新队列，当前任务未替换已有任务。");
        });
    }

    private void beginTask(String kind, String id, String url) {
        taskKind = kind;
        taskId = id;
        waitingForResult = true;
        taskToken = gate.begin(kind, id, url);
        armTimeout(taskToken);
        replaceWebView(taskToken);
        webView.loadUrl(url);
    }

    private void armTimeout(long token) {
        if (taskTimeout != null) handler.removeCallbacks(taskTimeout);
        if (paused) { taskTimeout = null; return; }
        taskTimeout = () -> {
            if (!operationActive() || paused || !gate.isActive(token)) return;
            waitingForResult = false;
            if (checkingLogin || "check".equals(taskKind)) {
                stopLoginCheck("登录检查超过 60 秒，已停止。请检查网络或在应用内打开 Pixiv。");
            } else if ("bookmark".equals(taskKind) || "unbookmark".equals(taskKind)) {
                stopBatch("队列超过 60 秒没有进展，已停止。已提交但未核验的作品标为待核验，不会自动重试。");
            } else {
                stopBatch("登录和令牌检查超过 60 秒，已停止，当前批次尚未提交。请检查网络后重试。");
            }
        };
        handler.postDelayed(taskTimeout, 60000L);
    }

    private void handleBookmarkResult(String id, String json) {
        if (!reportedIds.add(id)) return;
        String state = "fail", detail = "返回值无效";
        try {
            JSONObject value = new JSONObject(json);
            state = value.optString("state", "fail");
            detail = value.optString("detail", "");
        } catch (Exception ignored) {}
        String label;
        if ("ok".equals(state) || "removed".equals(state) || "changed".equals(state)) {
            ok++;
            if ("changed".equals(state)) converted++;
            label = "removed".equals(state) ? "已取消" : "changed".equals(state) ? "已转换" : "成功";
        } else if ("skip".equals(state)) {
            skip++; label = "跳过";
            detail = (batchRemove ? "未收藏，跳过" : "收藏模式相同，跳过") + suffix(detail);
        } else if ("wrongid".equals(state) || "missing".equals(state)) {
            invalid++; label = "无效/跳过";
        } else if ("pending".equals(state)) {
            pendingCount++; label = "待核验";
        } else if ("stopped".equals(state)) {
            label = "未提交";
        } else {
            fail++;
            label = "auth".equals(state) ? "登录/权限受限" : "blocked".equals(state) ? "访问受限" : "失败";
        }
        recordResult(id, label, detail);
        appendLog("[" + reportedIds.size() + "/" + currentIds.size() + "] " + id + " " + label + suffix(detail));
        if (!"pending".equals(state)) {
            final boolean journaled;
            synchronized (taskLock) { journaled = pendingMutations.remove(id); }
            if (journaled) {
                final String token = Long.toString(taskToken);
                stateIo.execute(() -> {
                    try { recovery.markVerified(token, id); }
                    catch (Exception e) { postFileMessage("保存核验状态失败；恢复时将保守显示待核验：" + e.getMessage()); }
                });
            }
        }
        batchIndex = reportedIds.size();
        progress.setProgress((int) Math.round(batchIndex * 100.0 / currentIds.size()));
        if (!paused) armTimeout(taskToken);
        persistState();
    }

    private void togglePause() {
        if (!running) return;
        paused = !paused;
        pauseBtn.setText(paused ? "继续" : "暂停");
        if (paused) {
            if (taskTimeout != null) handler.removeCallbacks(taskTimeout);
            taskTimeout = null;
            webView.evaluateJavascript("if(window.PixivBatchTask)PixivBatchTask.pause();", null);
            appendLog("已请求暂停：已发出的请求会完成，不再发出新请求；继续后核验并处理队列。");
        } else {
            webView.evaluateJavascript("if(window.PixivBatchTask)PixivBatchTask.resume();", null);
            appendLog("继续任务。");
            if (batchQueueActive) armTimeout(taskToken); else if (!batchCsrf.isEmpty()) processNext(); else armTimeout(taskToken);
        }
        persistState();
    }

    private String suffix(String s) {
        return (s == null || s.isEmpty()) ? "" : "（" + s + "）";
    }

    private void finishBatch() {
        running = false;
        paused = false;
        waitingForResult = false;
        cancelPending();
        setEditingEnabled(true);
        startBtn.setEnabled(true);
        pauseBtn.setEnabled(false);
        pauseBtn.setText("暂停");
        stopBtn.setEnabled(false);
        progress.setProgress(100);
        if (batchRemove) {
            appendLog(String.format(Locale.CHINA, "完成：已取消 %d，未收藏跳过 %d，无效/不存在 %d，失败 %d。", ok, skip, invalid, fail));
        } else {
            appendLog(String.format(Locale.CHINA, "完成：成功 %d（其中转换 %d），同模式跳过 %d，无效/不存在 %d，失败 %d。", ok, converted, skip, invalid, fail));
        }
        persistState();
    }

    private void stopBatch(String reason) {
        if (!running) return;
        synchronized (taskLock) {
            batchQueueActive = false;
            for (String id : pendingMutations) {
                if (reportedIds.add(id)) {
                    pendingCount++;
                    recordResult(id, "待核验", "操作曾提交但尚未核验；请在 Pixiv 核对，不会自动重试");
                }
            }
            running = false;
        }
        paused = false;
        waitingForResult = false;
        cancelPending();
        setEditingEnabled(true);
        startBtn.setEnabled(true);
        pauseBtn.setEnabled(false);
        pauseBtn.setText("暂停");
        stopBtn.setEnabled(false);
        appendLog(reason + (pendingCount == 0 ? "" : " 待核验 " + pendingCount + " 个，请核对后再手动处理。"));
        persistState();
    }

    private String userStopReason() {
        if (batchQueueActive) return "用户已停止。未提交的作品保留在输入中，已提交但未核验的作品标为待核验。";
        return "用户已停止。";
    }

    private void setEditingEnabled(boolean enabled) {
        for (View control : editControls) control.setEnabled(enabled);
    }

    private void cancelPending() {
        batchQueueActive = false;
        gate.cancel();
        batchCsrf = "";
        if (taskTimeout != null) handler.removeCallbacks(taskTimeout);
        taskTimeout = null;
        if (webView != null) {
            webView.evaluateJavascript("if(window.PixivBatchTask)PixivBatchTask.cancel();", null);
            webView.stopLoading();
        }
        closeTaskPort();
    }

    private void clearLoginSession() {
        if (operationActive()) return;
        new AlertDialog.Builder(this)
                .setTitle("清除 Pixiv 登录")
                .setMessage("将清除本应用的 Pixiv 登录会话、网页和图片缓存。已设为壁纸的图片可在设置中清除。")
                .setNegativeButton("返回", null)
                .setPositiveButton("清除", (dialog, which) -> {
                    clearingLogin = true;
                    setEditingEnabled(false);
                    studio.closeGallery();
                    CookieManager cm = CookieManager.getInstance();
                    cm.removeAllCookies(value -> runOnUiThread(() -> {
                        if (!activityAlive) return;
                        cm.flush();
                        if (webView != null) {
                            webView.clearCache(true);
                            webView.clearHistory();
                            webView.loadUrl("about:blank");
                        }
                        android.webkit.WebStorage.getInstance().deleteAllData();
                        studio.closeGallery();
                        clearingLogin = false;
                        setEditingEnabled(true);
                        setLoginStatus("登录会话已清除");
                        appendLog("已清除本应用内的 Pixiv 登录会话。");
                        persistState();
                    }));
                })
                .show();
    }

    private void openProxySettings() {
        new AlertDialog.Builder(this)
                .setTitle("代理设置")
                .setMessage("安卓版本使用系统网络/VPN。使用 NekoBox 时，请开启 VPN/TUN 并确保本应用未被分应用规则排除。这里可打开 Android 的 VPN 设置。")
                .setNegativeButton("取消", null)
                .setPositiveButton("打开 VPN 设置", (dialog, which) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_VPN_SETTINGS));
                    } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
                    }
                })
                .show();
    }

    private void recordResult(String id, String result, String detail) {
        if (resultRows.length() == 0) resultRows.append("作品 ID\t结果\t说明\n");
        resultRows.append(id).append('\t').append(result == null ? "" : result).append('\t')
                .append(detail == null ? "" : detail.replace('\n', ' ')).append('\n');
        if (resultView != null) resultView.setText(resultRows.toString());
    }

    private void exportResults() {
        if (resultRows.length() == 0 || resultRows.toString().trim().equals("作品 ID\t结果\t说明")) {
            toast("还没有可导出的任务结果");
            return;
        }
        createTextFile("Pixiv收藏结果_" + timestamp() + ".txt", resultRows.toString(), REQ_EXPORT_RESULTS);
    }

    private void saveLog() {
        if (log == null || log.length() == 0) {
            toast("当前没有日志");
            return;
        }
        createTextFile("Pixiv处理日志_" + timestamp() + ".txt", log.getText().toString(), REQ_SAVE_LOG);
    }

    private String timestamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date());
    }

    private boolean beginFileSelection(int requestCode) {
        if (restoringState || fileBusy || recovery == null) { toast("正在处理文件，请稍后再试"); return false; }
        try { fileLease = recovery.claimFileOperation(storageOwner); }
        catch (Exception e) { toast(e.getMessage()); return false; }
        fileBusy = true; pendingFileRequest = requestCode;
        return true;
    }

    private void finishFileLease(String lease, String operationId) {
        recovery.releaseFileOperation(lease);
        runOnUiThread(() -> {
            if (!activityAlive || !fileLease.equals(lease)) return;
            fileLease = ""; fileBusy = false;
            if (pendingExportId.equals(operationId)) pendingExportId = "";
            pendingFileRequest = 0;
        });
    }

    private void openTextImport() {
        if (operationActive() || !beginFileSelection(REQ_IMPORT_TXT)) return;
        pendingExportId = "";
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE); intent.setType("text/plain");
        try { startActivityForResult(intent, REQ_IMPORT_TXT); }
        catch (Exception e) { finishFileLease(fileLease, ""); toast("无法打开文件选择器：" + e.getMessage()); }
    }

    private void createTextFile(String name, String content, int requestCode) {
        if (!beginFileSelection(requestCode)) return;
        final String lease = fileLease;
        fileIo.execute(() -> {
            try {
                RecoveryStore.Export operation = recovery.prepareOwnedExport(lease, requestCode, content);
                runOnUiThread(() -> {
                    if (!activityAlive || !recovery.isOwner(storageOwner)) { finishFileLease(lease, operation.getId()); return; }
                    launchExportPicker(name, operation);
                });
            } catch (Exception e) {
                recoverExport(name, requestCode, lease, e.getMessage());
            }
        });
    }

    private void recoverExport(String name, int requestCode, String lease, String detail) {
        try {
            final RecoveryStore.Export operation = recovery.pendingExport(lease, requestCode);
            runOnUiThread(() -> {
                if (!activityAlive || !recovery.isOwner(storageOwner)) { finishFileLease(lease, operation.getId()); return; }
                final boolean[] leaseRetained = { false };
                AlertDialog dialog = new AlertDialog.Builder(this).setTitle("上次保存尚未完成")
                        .setMessage("可继续保存这次操作的完整快照，或取消后重新导出。")
                        .setPositiveButton("继续上次保存", (d, w) -> { leaseRetained[0] = true; launchExportPicker(name, operation); })
                        .setNegativeButton("取消上次保存", (d, w) -> {
                            leaseRetained[0] = true; // onDismiss must not release queued/admitted cancellation.
                            try {
                                fileIo.execute(() -> {
                                    try {
                                        recovery.beginProviderIo(lease);
                                        recovery.clearOwnedExport(lease, operation.getId(), requestCode);
                                    } catch (Exception e) { postFileMessage("无法取消保存：" + e.getMessage()); }
                                    finally { finishFileLease(lease, operation.getId()); }
                                });
                            } catch (RuntimeException rejected) {
                                finishFileLease(lease, operation.getId());
                                postFileMessage("取消保存未排入队列：" + rejected.getMessage());
                            }
                        }).create();
                dialog.setOnDismissListener(d -> { if (!leaseRetained[0]) finishFileLease(lease, operation.getId()); });
                dialog.show();
            });
        } catch (Exception e) { finishFileLease(lease, ""); postFileMessage("文件保存失败：" + detail); }
    }

    private void launchExportPicker(String name, RecoveryStore.Export operation) {
        pendingExportId = operation.getId(); pendingFileRequest = operation.getRequestCode();
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE); intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, name);
        try { startActivityForResult(intent, operation.getRequestCode()); }
        catch (Exception e) { finishFileLease(fileLease, operation.getId()); toast("无法打开保存选择器；快照已保留：" + e.getMessage()); }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        handleFileResult(requestCode, resultCode, data);
    }

    private void handleFileResult(int requestCode, int resultCode, Intent data) {
        if (!activityAlive || recovery == null || requestCode != pendingFileRequest) return;
        if (requestCode != REQ_IMPORT_TXT && requestCode != REQ_EXPORT_RESULTS && requestCode != REQ_SAVE_LOG) return;
        if (!recovery.isOwner(storageOwner)) return;
        if (restoringState) {
            handler.postDelayed(() -> handleFileResult(requestCode, resultCode, data), 50);
            return;
        }
        final String operationId = pendingExportId; // Never read a later picker operation's identity inside the worker.
        if (requestCode != REQ_IMPORT_TXT && operationId.isEmpty()) { toast("保存操作标识缺失，未写入文件"); return; }
        try {
            if (fileLease.isEmpty()) fileLease = recovery.claimFileOperation(storageOwner); // Recreated picker/process: new runtime lease, same durable UUID.
        } catch (Exception e) { toast("另一个文件读写仍在进行，未接管此回调：" + e.getMessage()); return; }
        final String lease = fileLease;
        fileBusy = true;
        final Uri uri = data == null ? null : data.getData();
        fileIo.execute(() -> {
            try {
                recovery.beginProviderIo(lease); // Includes cancellation ownership; a retired picker may not clear a resumed operation.
                if (resultCode != RESULT_OK || uri == null) {
                    if (requestCode != REQ_IMPORT_TXT) recovery.clearOwnedExport(lease, operationId, requestCode);
                    return;
                }
                if (requestCode == REQ_IMPORT_TXT) {
                    final String text;
                    try (InputStream in = getContentResolver().openInputStream(uri)) { text = RecoveryStore.readText(in); }
                    runOnUiThread(() -> {
                        if (!activityAlive || !recovery.isOwner(storageOwner)) return;
                        input.setText(text); input.setSelection(input.length()); parseIds(false);
                        appendLog("已导入 TXT 并完成解析。"); persistState();
                    });
                } else {
                    // Validate the exact complete operation BEFORE opening/truncating provider output.
                    String content = recovery.readExport(operationId, requestCode);
                    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                        if (out == null) throw new IllegalStateException("无法打开输出文件");
                        out.write(content.getBytes(StandardCharsets.UTF_8)); out.flush();
                    }
                    recovery.clearOwnedExport(lease, operationId, requestCode); // Compare-and-clear exact UUID, never request category alone.
                    postFileMessage(requestCode == REQ_EXPORT_RESULTS ? "结果已导出" : "日志已保存");
                }
            } catch (Exception e) {
                postFileMessage("文件操作失败" + (requestCode == REQ_IMPORT_TXT ? "：" : "，保存快照仍保留：") + e.getMessage());
            } finally { finishFileLease(lease, operationId); }
        });
    }

    private void postFileMessage(String message) {
        runOnUiThread(() -> { if (activityAlive) { toast(message); appendLog(message); } });
    }

    private void scheduleSnapshot() {
        if (restoringState || recovery == null || !activityAlive) return;
        if (snapshotTask != null) handler.removeCallbacks(snapshotTask);
        snapshotTask = this::persistState;
        handler.postDelayed(snapshotTask, 500);
    }

    private void persistState() {
        if (restoringState || recovery == null || !activityAlive) return;
        if (snapshotTask != null) handler.removeCallbacks(snapshotTask);
        snapshotTask = null;
        Map<String, String> values = new HashMap<>();
        values.put("input", input.getText().toString());
        values.put("results", resultRows.toString());
        values.put("log", log.getText().toString());
        values.put("ids", joinIds(currentIds));
        values.put("private", Boolean.toString(privateRadio.isChecked()));
        values.put("remove", Boolean.toString(batchRemove));
        values.put("index", Integer.toString(batchIndex));
        values.put("progress", Integer.toString(progress.getProgress()));
        values.put("active", Boolean.toString(running || checkingLogin));
        values.put("wallpaperOnly", Boolean.toString(wallpaperOnly));
        values.put("loginStatus", loginStatus.getText().toString());
        values.put("ok", Integer.toString(ok)); values.put("converted", Integer.toString(converted));
        values.put("skip", Integer.toString(skip)); values.put("invalid", Integer.toString(invalid)); values.put("fail", Integer.toString(fail));
        latestSnapshot = recovery.captureSnapshot(storageOwner, values);
        final RecoveryStore.Snapshot captured = latestSnapshot;
        stateIo.execute(() -> {
            try { recovery.commitSnapshot(captured); }
            catch (Exception e) { postFileMessage("任务恢复数据未保存：" + e.getMessage()); }
        });
    }

    private String joinIds(List<String> ids) {
        StringBuilder value = new StringBuilder();
        for (String id : ids) { if (value.length() > 0) value.append(','); value.append(id); }
        return value.toString();
    }

    private void restoreState() {
        stateIo.execute(() -> {
            Map<String, String> values = new HashMap<>();
            List<String> pending = new ArrayList<>();
            String error = "";
            if (recovery != null) {
                RecoveryStore.Restored restored;
                try { restored = recovery.restoreStopped(storageOwner); }
                catch (Exception retired) { return; }
                values = restored.getSnapshot();
                pending = restored.getPendingIds();
                StringBuilder errors = new StringBuilder();
                for (String message : restored.getErrors()) { if (errors.length() > 0) errors.append('\n'); errors.append(message); }
                error = errors.toString();
            }
            final Map<String, String> saved = values;
            final List<String> uncertain = pending;
            final String failure = error;
            runOnUiThread(() -> {
                if (!activityAlive) return;
                input.setText(saved.get("input"));
                resultRows.setLength(0); resultRows.append(saved.containsKey("results") ? saved.get("results") : "");
                resultView.setText(resultRows.length() == 0 ? "暂无结果" : resultRows.toString());
                if (saved.containsKey("log")) log.setText(saved.get("log"));
                currentIds = saved.containsKey("ids") && !saved.get("ids").isEmpty() ?
                        new ArrayList<>(Arrays.asList(saved.get("ids").split(","))) : PixivIdParser.extract(input.getText().toString());
                batchIndex = number(saved, "index"); ok = number(saved, "ok"); converted = number(saved, "converted");
                skip = number(saved, "skip"); invalid = number(saved, "invalid"); fail = number(saved, "fail");
                batchRemove = Boolean.parseBoolean(saved.get("remove"));
                privateRadio.setChecked(Boolean.parseBoolean(saved.get("private")));
                publicRadio.setChecked(!privateRadio.isChecked());
                progress.setProgress(Math.max(0, Math.min(100, number(saved, "progress"))));
                detected.setText("已识别：" + currentIds.size() + " 个作品（恢复）");
                // Session secrets never enter the snapshot; always re-check login for a new task.
                setLoginStatus("登录状态：需重新检查");
                if (Boolean.parseBoolean(saved.get("wallpaperOnly"))) studio.showImmersive(true);
                if (Boolean.parseBoolean(saved.get("interrupted")))
                    appendLog("上次任务因页面重建或进程退出而中断，已恢复为停止状态；不会自动重试。未报告的作品仍在输入中。");
                pendingCount = uncertain.size();
                for (String id : uncertain) {
                    if (!resultRows.toString().contains("\n" + id + "\t待核验"))
                        recordResult(id, "待核验（恢复）", "上次操作可能已提交；请在 Pixiv 核对，不会自动重试");
                }
                if (!uncertain.isEmpty()) appendLog("恢复了 " + uncertain.size() + " 个待核验作品。请先核对实际收藏状态。");
                if (!failure.isEmpty()) appendLog("恢复文件读取失败：" + failure);
                restoringState = false;
                setEditingEnabled(true); startBtn.setEnabled(true);
                persistState();
            });
        });
    }

    private int number(Map<String, String> values, String key) {
        try { return Integer.parseInt(values.get(key)); } catch (Exception e) { return 0; }
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        persistState(); // Files carry text; only the small picker identity enters Bundle.
        outState.putString("export_operation", pendingExportId);
        outState.putInt("file_request", pendingFileRequest);
        outState.putInt("studio_tab", studio.selectedTab());
        super.onSaveInstanceState(outState);
    }

    @Override protected void onPause() {
        persistState();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    private void setLoginStatus(String status) {
        loginStatus.setText(status);
        studio.loginStatus(status);
    }

    private void applyNativeViewInsets() {
        if (batchRootView != null) {
            batchRootView.setPadding(lastInsetLeft, lastInsetTop, lastInsetRight, lastInsetBottom);
        }
        if (account != null) {
            account.getView().setPadding(lastInsetLeft, lastInsetTop, lastInsetRight, lastInsetBottom);
        }
    }

    private void applySystemTheme(boolean isDark, int artColorArgb) {
        if (design != null) {
            design.update(new StudioColors(!isDark, artColorArgb));
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController ctrl = getWindow().getInsetsController();
            if (ctrl != null) {
                int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctrl.setSystemBarsAppearance(isDark ? 0 : mask, mask);
            }
        } else {
            View decor = getWindow().getDecorView();
            int flags = decor.getSystemUiVisibility();
            if (isDark) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    private void showWeb(String url) {
        if (operationActive()) { toast("请先结束当前任务"); return; }
        if (account != null) return;
        checkingAfterAccount = PIXIV_LOGIN.equals(url);
        account = new PixivAccountPage(this, design, this::closeAccount);
        account.getView().setPadding(lastInsetLeft, lastInsetTop, lastInsetRight, lastInsetBottom);
        studio.getView().setVisibility(View.GONE);
        root.addView(account.getView(), new FrameLayout.LayoutParams(-1, -1));
        accountBackCallback = new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (account != null) {
                    if (!account.back()) closeAccount();
                }
            }
        };
        getOnBackPressedDispatcher().addCallback(this, accountBackCallback);
        account.open(url);
    }

    private void closeAccount() {
        if (account == null) return;
        if (accountBackCallback != null) {
            accountBackCallback.remove();
            accountBackCallback = null;
        }
        root.removeView(account.getView());
        account.destroy();
        account = null;
        CookieManager.getInstance().flush();
        studio.getView().setVisibility(View.VISIBLE);
        studio.returnFromLogin();
        if (checkingAfterAccount) startLoginCheck();
        checkingAfterAccount = false;
    }

    @Override protected void onDestroy() {
        if (running) stopBatch("页面已关闭；已提交但未核验的作品需要手动核对。");
        persistState();
        activityAlive = false;
        if (account != null) account.destroy();
        studio.destroy();
        closeTaskPort();
        bridgeIo.shutdown();
        if (recovery != null && storageOwner != null) recovery.retireOwner(storageOwner);
        setCheckingLoginState(false);
        batchCsrf = "";
        gate.cancel();
        handler.removeCallbacksAndMessages(null);
        fileIo.shutdown();
        stateIo.shutdown();
        if (webView != null) {
            taskLayer.removeView(webView);
            webView.destroy();
        }
        super.onDestroy();
    }

    private class JsBridge {
        boolean submitted(String token, String idsJson) {
            // Bridge private-file I/O runs outside taskLock; the directory monitor never covers provider I/O.
            List<String> ids = new ArrayList<>();
            final RecoveryStore.Snapshot snapshot;
            synchronized (taskLock) {
                if (!running || !batchQueueActive || !Long.toString(taskToken).equals(token) || recovery == null) return false;
                try {
                    JSONArray values = new JSONArray(idsJson);
                    if (values.length() < 1 || values.length() > 5) return false;
                    for (int i = 0; i < values.length(); i++) {
                        String id = values.getString(i);
                        if (!currentIds.contains(id)) return false;
                        ids.add(id);
                    }
                } catch (Exception e) { return false; }
                pendingMutations.addAll(ids);
                snapshot = latestSnapshot;
            }
            try {
                if (!recovery.commitSnapshot(snapshot) && !recovery.commitCurrentSnapshot(storageOwner)) return false;
                recovery.markSubmitted(token, ids);
                synchronized (taskLock) {
                    if (!running || !batchQueueActive || !Long.toString(taskToken).equals(token) || !recovery.isOwner(storageOwner)) return false;
                }
                runOnUiThread(() -> {
                    if (running && batchQueueActive && !paused && Long.toString(taskToken).equals(token)) armTimeout(taskToken);
                });
                return true;
            } catch (Exception e) { return false; }
        }

        void event(String token, String state, String detail) {
            runOnUiThread(() -> {
                if (!running || !batchQueueActive || !Long.toString(taskToken).equals(token)) return;
                if ("done".equals(state)) finishBatch();
                else if ("stopped".equals(state)) stopBatch(detail);
            });
        }

        void result(String token, String kind, String id, String json) {
            runOnUiThread(() -> {
                if (!operationActive()) return;
                long received;
                try { received = Long.parseLong(token); } catch (Exception e) { return; }
                if (batchQueueActive) {
                    if (!running || received != taskToken || !taskKind.equals(kind) || !currentIds.contains(id)) return;
                    handleBookmarkResult(id, json);
                    return;
                }
                if (!gate.complete(received, kind, id)) return;
                waitingForResult = false;
                if (taskTimeout != null) handler.removeCallbacks(taskTimeout);

                if ("check".equals(kind)) {
                    setCheckingLoginState(false);
                    setEditingEnabled(true);
                    try {
                        JSONObject value = new JSONObject(json);
                        if ("ok".equals(value.optString("state"))) {
                            String uid = value.optString("userId", "");
                            setLoginStatus(uid.isEmpty() ? "已登录 Pixiv" : "已登录 · Pixiv 用户 " + uid);
                            appendLog(uid.isEmpty() ? "登录检查成功：会话有效。" : "登录检查成功：Pixiv 用户 " + uid + "。");
                        } else {
                            setLoginStatus("登录状态：未登录或检查失败");
                            appendLog("登录检查失败：" + value.optString("detail", "请先登录 Pixiv"));
                        }
                    } catch (Exception e) {
                        setLoginStatus("登录状态：检查失败");
                        appendLog("登录检查返回值无效。");
                    }
                    cancelPending();
                        persistState();
                    return;
                }

                if ("login".equals(kind)) {
                    try {
                        JSONObject value = new JSONObject(json);
                        if ("ok".equals(value.optString("state"))) {
                            String csrf = value.optString("csrf", "");
                            if (!csrf.matches("^[A-Za-z0-9_-]{20,128}$")) {
                                setLoginStatus("登录状态：会话有效，但令牌失败");
                                stopBatch("登录已确认，但未取得有效收藏安全令牌，当前批次尚未提交。");
                                return;
                            }
                            String uid = value.optString("userId", "");
                            setLoginStatus(uid.isEmpty() ? "已登录 Pixiv" : "已登录 · Pixiv 用户 " + uid);
                            batchCsrf = csrf;
                            appendLog("登录会话与收藏安全令牌均已取得，"
                                    + (batchRemove ? "开始每组最多 5 条取消并核验。" : "开始快速队列并逐个核验。"));
                            if (!paused) processNext();
                        } else {
                            setLoginStatus("登录状态：未登录或检查失败");
                            stopBatch(value.optString("detail", "请先登录 Pixiv"));
                        }
                    } catch (Exception e) {
                        stopBatch("登录和令牌检查返回值无效，当前批次尚未提交。");
                    }
                } else {
                    handleBookmarkResult(id, json);
                }
            });
        }
    }

    private Button button(String title) {
        return design.button(title, false, null);
    }

    private int dp(int n) {
        return (int) (n * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void appendLog(String s) {
        if (log == null) return;
        if (log.length() > 0) log.append("\n");
        log.append(s);
        log.post(() -> {
            if (log.getLayout() != null) {
                int bottom = log.getLayout().getHeight() - log.getHeight() + log.getPaddingTop() + log.getPaddingBottom();
                log.scrollTo(0, Math.max(0, bottom));
            }
        });
    }

    private void hideKeyboard() {
        View v = getCurrentFocus();
        if (v != null) {
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
        }
    }
}
