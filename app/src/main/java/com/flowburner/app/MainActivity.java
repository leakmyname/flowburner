package com.flowburner.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class MainActivity extends Activity {

    private Store store;
    private ConsumeHolder holder;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView tvSpeed;
    private TextView tvBits;
    private TextView tvTotal;
    private TextView tvRequests;
    private TextView tvTime;
    private TextView tvCurrent;
    private TextView tvEffective;
    private TextView tvNote;
    private TextView tvThreadsValue;
    private SeekBar sbThreads;
    private EditText etLimit;
    private Button btnToggle;
    private LinearLayout subsContainer;
    private LinearLayout targetsContainer;
    private TextView tvTargetCount;
    private List<Store.Target> targets = new ArrayList<>();
    private List<Store.Sub> subs = new ArrayList<>();
    private String selectedId = "";
    private boolean running;
    private boolean starting;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!ConsumeService.active) {
                holder.sampleSpeed();
            }
            refreshStatus();
            ui.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        store = new Store(this);
        holder = ConsumeHolder.get();
        bindViews();
        askNotificationPermission();
        loadData();
        renderAll();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.post(ticker);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(ticker);
        super.onPause();
    }

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    private void bindViews() {
        tvSpeed = findViewById(R.id.tv_speed);
        tvBits = findViewById(R.id.tv_bits);
        tvTotal = findViewById(R.id.tv_total);
        tvRequests = findViewById(R.id.tv_requests);
        tvTime = findViewById(R.id.tv_time);
        tvCurrent = findViewById(R.id.tv_current);
        tvEffective = findViewById(R.id.tv_effective);
        tvNote = findViewById(R.id.tv_note);
        tvThreadsValue = findViewById(R.id.tv_threads_value);
        sbThreads = findViewById(R.id.sb_threads);
        etLimit = findViewById(R.id.et_limit);
        btnToggle = findViewById(R.id.btn_toggle);
        subsContainer = findViewById(R.id.subs_container);
        targetsContainer = findViewById(R.id.targets_container);
        tvTargetCount = findViewById(R.id.tv_target_count);

        sbThreads.setMax(ConsumeEngine.MAX_THREADS - 1);
        int t = Math.max(1, Math.min(store.threads(), ConsumeEngine.MAX_THREADS));
        sbThreads.setProgress(t - 1);
        tvThreadsValue.setText(String.valueOf(t));
        sbThreads.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                tvThreadsValue.setText(String.valueOf(progress + 1));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                store.setThreads(seekBar.getProgress() + 1);
            }
        });
        long limit = store.limitMb();
        etLimit.setText(limit > 0 ? String.valueOf(limit) : "");

        btnToggle.setOnClickListener(v -> {
            if (holder.engine.isRunning()) {
                stopConsume();
            } else {
                startConsume();
            }
        });

        findViewById(R.id.btn_add_sub).setOnClickListener(v -> showSubDialog(null));
        findViewById(R.id.btn_add_target).setOnClickListener(v -> showTargetDialog());
    }

    private void loadData() {
        subs = store.subs();
        targets = store.targets();
        selectedId = store.selectedTargetId();
        boolean found = false;
        for (Store.Target t : targets) {
            if (t.id.equals(selectedId)) {
                found = true;
                break;
            }
        }
        if (!found) {
            selectedId = targets.isEmpty() ? "" : targets.get(0).id;
            store.setSelectedTargetId(selectedId);
        }
    }

    private void renderAll() {
        renderSubs();
        renderTargets();
        refreshStatus();
    }

    private void renderSubs() {
        subsContainer.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(this);
        if (subs.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有订阅，点上面的「添加订阅」");
            empty.setPadding(0, dp(8), 0, dp(8));
            subsContainer.addView(empty);
            return;
        }
        for (final Store.Sub s : subs) {
            View row = inf.inflate(R.layout.item_sub, subsContainer, false);
            ((TextView) row.findViewById(R.id.sub_name)).setText(s.name);
            ((TextView) row.findViewById(R.id.sub_url)).setText(s.url);
            String meta = s.count + " 个地址" + (s.updatedAt > 0 ? " · 已更新" : " · 未更新");
            ((TextView) row.findViewById(R.id.sub_meta)).setText(meta);
            row.findViewById(R.id.sub_refresh).setOnClickListener(v -> refreshSub(s));
            row.findViewById(R.id.sub_edit).setOnClickListener(v -> showSubDialog(s));
            row.findViewById(R.id.sub_delete).setOnClickListener(v -> confirmDeleteSub(s));
            subsContainer.addView(row);
        }
    }

    private void renderTargets() {
        targetsContainer.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(this);
        tvTargetCount.setText(targets.size() + " 个");
        if (targets.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有目标地址，可以刷新订阅或手动添加");
            empty.setPadding(0, dp(8), 0, dp(8));
            targetsContainer.addView(empty);
            return;
        }
        for (final Store.Target t : targets) {
            View row = inf.inflate(R.layout.item_target, targetsContainer, false);
            RadioButton rb = row.findViewById(R.id.target_radio);
            rb.setChecked(t.id.equals(selectedId));
            ((TextView) row.findViewById(R.id.target_name)).setText(t.name);
            ((TextView) row.findViewById(R.id.target_url)).setText(t.url);
            String meta;
            if (TextUtils.isEmpty(t.resolvedUrl)) {
                meta = "未解析（开始时会自动解析）";
            } else if (t.useOriginal) {
                meta = "缓存：原地址（跳转目标不可用）";
            } else if (!t.resolvedUrl.equals(t.url)) {
                meta = "缓存跳转地址：" + t.resolvedUrl;
            } else {
                meta = "直接下载，无需跳转";
            }
            ((TextView) row.findViewById(R.id.target_meta)).setText(meta);
            row.setOnClickListener(v -> {
                selectedId = t.id;
                store.setSelectedTargetId(t.id);
                renderTargets();
                refreshStatus();
            });
            row.findViewById(R.id.target_delete).setOnClickListener(v -> confirmDeleteTarget(t));
            targetsContainer.addView(row);
        }
    }

    private void refreshStatus() {
        ConsumeEngine e = holder.engine;
        boolean isRunning = e.isRunning();
        running = isRunning;
        if (starting && !isRunning) {
            btnToggle.setText("正在启动...");
        } else {
            btnToggle.setText(isRunning ? "停止" : "开始消耗");
        }
        tvSpeed.setText(Formatter.speed(holder.currentSpeed));
        tvBits.setText(Formatter.bits(holder.currentSpeed));
        tvTotal.setText(Formatter.bytes(e.totalBytes()));
        tvRequests.setText(String.valueOf(e.requestCount()));
        long end = holder.endAt > 0 ? holder.endAt : System.currentTimeMillis();
        long elapsed = holder.startAt > 0 ? Math.max(0, end - holder.startAt) : 0;
        tvTime.setText(Formatter.duration(elapsed));
        tvNote.setText(holder.status);

        Store.Target t = null;
        for (Store.Target x : targets) {
            if (x.id.equals(selectedId)) {
                t = x;
                break;
            }
        }
        if (t == null) {
            tvCurrent.setText("未选择地址");
            tvEffective.setText("");
        } else {
            tvCurrent.setText(t.url);
            String eff = t.resolvedUrl;
            tvEffective.setText(TextUtils.isEmpty(eff) || eff.equals(t.url) ? "" : "跳转后：" + eff);
        }
    }

    private void startConsume() {
        Store.Target target = null;
        for (Store.Target t : targets) {
            if (t.id.equals(selectedId)) {
                target = t;
                break;
            }
        }
        if (target == null) {
            toast("先选择一个目标地址");
            return;
        }
        final Store.Target finalTarget = target;
        int threads = sbThreads.getProgress() + 1;
        store.setThreads(threads);
        long limit = 0;
        String txt = etLimit.getText().toString().trim();
        if (!txt.isEmpty()) {
            try {
                limit = Long.parseLong(txt);
            } catch (NumberFormatException ignored) {
            }
        }
        limit = Math.max(0, limit);
        store.setLimitMb(limit);
        starting = true;
        btnToggle.setText("正在启动...");
        ConsumeService.start(this);
        holder.start(this, store, finalTarget, threads, limit, new Runnable() {
            @Override
            public void run() {
                ui.post(() -> {
                    starting = false;
                    if (!holder.engine.isRunning()) {
                        ConsumeService.stop(MainActivity.this);
                    }
                    loadData();
                    renderTargets();
                    refreshStatus();
                });
            }
        });
    }

    private void stopConsume() {
        starting = false;
        holder.stop();
        ConsumeService.stop(this);
        btnToggle.setText("开始消耗");
        refreshStatus();
    }

    private void refreshSub(final Store.Sub sub) {
        toast("正在刷新订阅…");
        new Thread(() -> {
            try {
                String text = SubFetcher.fetch(sub.url);
                List<String> urls = UrlResolver.parseLines(text);
                ui.post(() -> applySubUrls(sub, urls));
            } catch (final Exception e) {
                ui.post(() -> toast("订阅获取失败：" + e.getMessage()));
            }
        }).start();
    }

    private void applySubUrls(Store.Sub sub, List<String> urls) {
        synchronized (Store.LOCK) {
            subs = store.subs();
            targets = store.targets();
            Set<String> wanted = new HashSet<>(urls);
            List<Store.Target> next = new ArrayList<>();
            for (Store.Target t : targets) {
                if (!sub.id.equals(t.subId)) {
                    next.add(t);
                }
            }
            for (Store.Target t : targets) {
                if (sub.id.equals(t.subId) && wanted.contains(t.url)) {
                    next.add(t);
                    wanted.remove(t.url);
                }
            }
            for (String url : wanted) {
                Store.Target t = new Store.Target();
                t.id = UUID.randomUUID().toString();
                t.name = UrlResolver.displayName(url);
                t.url = url;
                t.subId = sub.id;
                t.resolvedUrl = "";
                t.resolvedAt = 0;
                next.add(t);
            }
            targets = next;
            store.saveTargets(targets);

            for (Store.Sub s : subs) {
                if (s.id.equals(sub.id)) {
                    s.count = urls.size();
                    s.updatedAt = System.currentTimeMillis();
                }
            }
            store.saveSubs(subs);
            loadData();
        }
        renderAll();
        toast("订阅已更新，共 " + urls.size() + " 个地址");
    }

    private void confirmDeleteSub(final Store.Sub sub) {
        new AlertDialog.Builder(this)
                .setTitle("删除订阅")
                .setMessage("会同时删除这个订阅导入的地址，确定吗？")
                .setPositiveButton("删除", (d, w) -> {
                    synchronized (Store.LOCK) {
                        List<Store.Sub> list = store.subs();
                        for (int i = list.size() - 1; i >= 0; i--) {
                            if (list.get(i).id.equals(sub.id)) {
                                list.remove(i);
                            }
                        }
                        store.saveSubs(list);
                        List<Store.Target> ts = store.targets();
                        for (int i = ts.size() - 1; i >= 0; i--) {
                            if (sub.id.equals(ts.get(i).subId)) {
                                ts.remove(i);
                            }
                        }
                        store.saveTargets(ts);
                        loadData();
                    }
                    renderAll();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmDeleteTarget(final Store.Target target) {
        synchronized (Store.LOCK) {
            List<Store.Target> ts = store.targets();
            for (int i = ts.size() - 1; i >= 0; i--) {
                if (ts.get(i).id.equals(target.id)) {
                    ts.remove(i);
                }
            }
            store.saveTargets(ts);
            loadData();
        }
        renderAll();
    }

    private void showSubDialog(final Store.Sub editing) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);
        final EditText etName = new EditText(this);
        etName.setHint("订阅名称");
        final EditText etUrl = new EditText(this);
        etUrl.setHint("订阅链接（每行一个 http/https 地址）");
        if (editing != null) {
            etName.setText(editing.name);
            etUrl.setText(editing.url);
        }
        box.addView(etName);
        box.addView(etUrl);
        new AlertDialog.Builder(this)
                .setTitle(editing == null ? "添加订阅" : "编辑订阅")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    String name = etName.getText().toString().trim();
                    String url = etUrl.getText().toString().trim();
                    if (!url.startsWith("http://") && !url.startsWith("https://")) {
                        toast("订阅链接需要以 http:// 或 https:// 开头");
                        return;
                    }
                    synchronized (Store.LOCK) {
                        List<Store.Sub> list = store.subs();
                        if (editing == null) {
                            Store.Sub s = new Store.Sub();
                            s.id = UUID.randomUUID().toString();
                            s.name = name.isEmpty() ? UrlResolver.displayName(url) : name;
                            s.url = url;
                            list.add(s);
                            store.saveSubs(list);
                            loadData();
                            renderAll();
                            refreshSub(s);
                        } else {
                            Store.Sub changedSub = null;
                            for (Store.Sub s : list) {
                                if (s.id.equals(editing.id)) {
                                    boolean changed = !s.url.equals(url);
                                    s.name = name.isEmpty() ? UrlResolver.displayName(url) : name;
                                    s.url = url;
                                    if (changed) {
                                        s.count = 0;
                                        s.updatedAt = 0;
                                        changedSub = s;
                                    }
                                }
                            }
                            store.saveSubs(list);
                            loadData();
                            renderAll();
                            if (changedSub != null) {
                                refreshSub(changedSub);
                            }
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showTargetDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);
        final EditText etUrl = new EditText(this);
        etUrl.setHint("目标地址，一行一个");
        etUrl.setMinLines(3);
        etUrl.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        box.addView(etUrl);
        new AlertDialog.Builder(this)
                .setTitle("手动添加地址")
                .setView(box)
                .setPositiveButton("添加", (d, w) -> {
                    List<String> urls = UrlResolver.parseLines(etUrl.getText().toString());
                    if (urls.isEmpty()) {
                        toast("没有识别到有效的 http/https 地址");
                        return;
                    }
                    synchronized (Store.LOCK) {
                        List<Store.Target> ts = store.targets();
                        Set<String> exist = new HashSet<>();
                        for (Store.Target t : ts) {
                            exist.add(t.url);
                        }
                        int added = 0;
                        for (String u : urls) {
                            if (exist.contains(u)) {
                                continue;
                            }
                            Store.Target t = new Store.Target();
                            t.id = UUID.randomUUID().toString();
                            t.name = UrlResolver.displayName(u);
                            t.url = u;
                            t.subId = "";
                            t.resolvedUrl = "";
                            ts.add(t);
                            exist.add(u);
                            added++;
                        }
                        store.saveTargets(ts);
                        loadData();
                        toast("已添加 " + added + " 个地址");
                    }
                    renderAll();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
