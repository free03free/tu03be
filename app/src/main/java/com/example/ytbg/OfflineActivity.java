package com.example.ytbg;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** تنزيل فيديوهات فيسبوك أو روابط الفيديو المباشرة، ومشاهدتها دون إنترنت. */
public class OfflineActivity extends Activity {

    private static final Pattern LINK = Pattern.compile("https://\\S+");
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::refresh;
    private LinearLayout root, list;
    private FrameLayout player;
    private VideoView video;
    private EditText input;
    private DownloadManager dm;
    private android.content.SharedPreferences prefs;
    private File current;
    private boolean wasPlaying;
    private int lastPos;
    private TextView space;
    private final Map<String, android.graphics.Bitmap> thumbs = new HashMap<>();
    private final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.Set<File> selected = new java.util.HashSet<>();
    private final java.util.List<File> shownFiles = new java.util.ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Compat.routeBack(this);
        Guard.applySecure(this);
        dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        prefs = getSharedPreferences("offline", MODE_PRIVATE);

        FrameLayout frame = new FrameLayout(this);
        frame.setFitsSystemWindows(true);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(24, 24, 24, 24);
        TextView title = text("التنزيلات (للمشاهدة دون إنترنت)");
        title.setTextSize(20);
        root.addView(title);
        input = new EditText(this);
        input.setHint("الصق رابط فيسبوك أو mp4 (روابط يوتيوب تُفتح في تطبيقه)");
        input.setSingleLine(true);
        root.addView(input);
        root.addView(button("تنزيل", v -> add(input.getText().toString())));
        root.addView(button("إضافة فيديو من الهاتف", v -> pick()));
        root.addView(button("فتح تنزيلات يوتيوب", v -> openYouTube()));
        root.addView(button("الإعدادات", v -> settings()));
        space = text("");
        root.addView(space);
        LinearLayout bulk = new LinearLayout(this);
        bulk.addView(button("تحديد الكل", v -> {
            if (selected.containsAll(shownFiles)) selected.clear();
            else selected.addAll(shownFiles);
            refresh();
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        bulk.addView(button("حذف المحدد", v -> deleteSelected()), new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(bulk);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        frame.addView(root);

        player = new FrameLayout(this);
        player.setBackgroundColor(Color.BLACK);
        player.setVisibility(View.GONE);
        video = new VideoView(this);
        player.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        frame.addView(player);
        setContentView(frame);

        video.setOnCompletionListener(p -> {
            if (current != null) prefs.edit().remove("pos:" + current.getName()).apply();
            current = null;
            stopPlayer();
        });

        if (b == null) fromShare(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        fromShare(i);
    }

    private void fromShare(Intent i) {
        if (i != null && Intent.ACTION_SEND.equals(i.getAction())) add(i.getStringExtra(Intent.EXTRA_TEXT));
    }

    private TextView text(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setPadding(0, 12, 0, 12);
        return v;
    }

    private Button button(String t, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t);
        b.setOnClickListener(l);
        return b;
    }

    private void toast(String t) {
        Toast.makeText(getApplicationContext(), t, Toast.LENGTH_LONG).show();
    }

    private File dir() {
        return getExternalFilesDir(Environment.DIRECTORY_MOVIES);
    }

    private void add(String shared) {
        Matcher m = LINK.matcher(shared == null ? "" : shared);
        if (!m.find()) { toast("لا يوجد رابط https صالح"); return; }
        final String url = m.group();
        final String ua = WebSettings.getDefaultUserAgent(this);
        input.setText("");
        String h0 = String.valueOf(Uri.parse(url).getHost()).toLowerCase(Locale.US);
        if (h0.equals("youtu.be") || h0.equals("youtube.com") || h0.endsWith(".youtube.com")) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(YT));
                toast("اضغط «تنزيل» في يوتيوب واختر الدقة");
            } catch (Exception e) {
                toast("تطبيق يوتيوب غير مثبّت");
            }
            return;
        }
        toast("جارٍ فحص الرابط…");
        new Thread(() -> {
            String file = null, title = "", sd = null;
            String host = String.valueOf(Uri.parse(url).getHost()).toLowerCase(Locale.US);
            if (host.equals("fb.watch") || host.equals("facebook.com") || host.endsWith(".facebook.com")) {
                String[] r = FbResolver.resolve(url, ua);
                if (r != null) { file = r[0]; title = r[1]; sd = FbResolver.lastSd; }
            } else if (isVideo(url, ua)) {
                file = url;
                title = Uri.parse(url).getLastPathSegment();
            }
            final String f = file, t = title, low = sd;
            h.post(() -> {
                if (f == null) toast("لا يمكن تنزيل هذا الرابط (فيسبوك أو ملف فيديو مباشر فقط)");
                else if (low == null || isFinishing()) enqueue(f, t, ua);
                else new AlertDialog.Builder(this)
                        .setTitle("اختر الدقة")
                        .setItems(new String[]{"عالية HD", "عادية SD (حجم أقل)"},
                                (d, which) -> enqueue(which == 0 ? f : low, t, ua))
                        .show();
            });
        }).start();
    }

    private static final int REQ_PICK = 7301;
    private static final String YT = "com.google.android.youtube";

    private void pick() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), REQ_PICK);
        } catch (Exception e) {
            toast("لا يوجد منتقي ملفات");
        }
    }

    /** تنزيلات يوتيوب مشفّرة داخل تطبيقه، لذا نفتحها هناك فقط. */
    private void openYouTube() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/feed/downloads")).setPackage(YT));
        } catch (Exception e) {
            Intent i = getPackageManager().getLaunchIntentForPackage(YT);
            if (i != null) startActivity(i);
            else toast("تطبيق يوتيوب غير مثبّت");
        }
    }

    private void copyIn(Uri uri) {
        String name = "فيديو";
        try (Cursor c = getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0);
        } catch (Exception ignored) { }
        name = name.replaceAll("\\.[A-Za-z0-9]{2,4}$", "").replaceAll("[\\\\/:*?\"<>|#%\\s]+", " ").trim();
        if (name.length() > 60) name = name.substring(0, 60);
        final File out = new File(dir(), name + " " + System.currentTimeMillis() + ".mp4");
        final File part = new File(out.getPath() + ".part");
        toast("جارٍ إضافة الفيديو…");
        new Thread(() -> {
            boolean ok = false;
            try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                 java.io.OutputStream os = new java.io.FileOutputStream(part)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                ok = true;
            } catch (Exception ignored) { }
            final boolean done = ok && part.renameTo(out);
            if (!done) part.delete();
            h.post(() -> {
                toast(done ? "تمت إضافة الفيديو" : "تعذّرت إضافة الفيديو (تحقق من مساحة التخزين)");
                if (!isDestroyed()) refresh();
            });
        }).start();
    }

    private static boolean isVideo(String url, String ua) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Range", "bytes=0-1");
            int code = c.getResponseCode();
            String type = String.valueOf(c.getContentType()).toLowerCase(Locale.US);
            String path = String.valueOf(c.getURL().getPath()).toLowerCase(Locale.US);
            c.disconnect();
            return (code == 200 || code == 206) && (type.startsWith("video/")
                    || (type.startsWith("application/octet-stream") && path.matches(".*\\.(mp4|webm|mkv|3gp)")));
        } catch (Exception e) {
            return false;
        }
    }

    private void enqueue(String url, String title, String ua) {
        try {
            String name = String.valueOf(title).replaceAll("[\\\\/:*?\"<>|#%\\s]+", " ")
                    .replaceAll("(?i)\\.(mp4|webm|mkv|3gp)$", "").trim();
            if (name.length() > 60) name = name.substring(0, 60).trim();
            if (name.isEmpty() || name.equals("null")) name = "فيديو";
            name = name + " " + System.currentTimeMillis() + ".mp4";
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            if (on("wifi", false)) request.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI);
            dm.enqueue(request
                    .setTitle(name)
                    .addRequestHeader("User-Agent", ua)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_MOVIES, name));
            toast("بدأ التنزيل، ويُستأنف تلقائيًا عند عودة الإنترنت");
            refresh();
        } catch (Exception e) {
            toast("تعذّر بدء التنزيل");
        }
    }

    private void refresh() {
        h.removeCallbacks(tick);
        list.removeAllViews();
        shownFiles.clear();
        Map<String, Long> busy = new HashMap<>();
        try (Cursor c = dm.query(new DownloadManager.Query())) {
            while (c != null && c.moveToNext()) {
                int status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                if (status == DownloadManager.STATUS_SUCCESSFUL) continue;
                final long id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID));
                String name = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE));
                if (name == null || !name.endsWith(".mp4")) continue;
                long done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                long all = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                busy.put(name, id);
                String state = status == DownloadManager.STATUS_FAILED ? "فشل"
                        : status == DownloadManager.STATUS_PAUSED ? "بانتظار الشبكة"
                        : all > 0 ? (done * 100 / all) + "%" : "جارٍ التنزيل";
                list.addView(text(name + "\n" + state));
                list.addView(button(status == DownloadManager.STATUS_FAILED ? "إزالة" : "إلغاء",
                        v -> { dm.remove(id); refresh(); }));
            }
        }
        File[] files = dir() == null ? null : dir().listFiles();
        long used = 0;
        if (files != null) for (File f : files) used += f.length();
        space.setText("التنزيلات: " + mb(used) + "  •  المتاح: " + mb(dir() == null ? 0 : dir().getUsableSpace()));
        if (files != null) {
            Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (final File f : files) {
                if (busy.containsKey(f.getName()) || !f.getName().endsWith(".mp4")) continue;
                String shown = f.getName().replaceAll(" \\d+\\.mp4$", "");
                shownFiles.add(f);
                android.widget.CheckBox check = new android.widget.CheckBox(this);
                check.setText(shown + "  (" + mb(f.length()) + ")");
                check.setChecked(selected.contains(f));
                check.setOnCheckedChangeListener((v, on) -> {
                    if (on) selected.add(f);
                    else selected.remove(f);
                });
                if (on("thumbs", true)) list.addView(thumb(f));
                list.addView(check);
                LinearLayout row = new LinearLayout(this);
                row.addView(button("تشغيل", v -> play(f)), new LinearLayout.LayoutParams(0, -2, 1f));
                row.addView(button("حذف", v -> new AlertDialog.Builder(this)
                        .setMessage("حذف «" + shown + "»؟")
                        .setPositiveButton("حذف", (d, w) -> { f.delete(); refresh(); })
                        .setNegativeButton("إلغاء", null)
                        .show()), new LinearLayout.LayoutParams(0, -2, 1f));
                row.addView(button("تسمية", v -> rename(f)), new LinearLayout.LayoutParams(0, -2, 1f));
                list.addView(row);
            }
        }
        if (list.getChildCount() == 0) list.addView(text("لا توجد تنزيلات بعد"));
        if (!busy.isEmpty()) h.postDelayed(tick, 2000);
    }

    private void deleteSelected() {
        selected.retainAll(shownFiles);
        if (selected.isEmpty()) { toast("حدد فيديو أولًا"); return; }
        final java.util.List<File> doomed = new java.util.ArrayList<>(selected);
        new AlertDialog.Builder(this)
                .setMessage("حذف الفيديوهات المحددة (" + doomed.size() + ")؟")
                .setPositiveButton("حذف", (d, w) -> {
                    int failed = 0;
                    for (File f : doomed) if (!f.delete() && f.exists()) failed++;
                    selected.clear();
                    if (failed > 0) toast("تعذّر حذف " + failed);
                    refresh();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private boolean on(String key, boolean def) {
        return prefs.getBoolean(key, def);
    }

    private static String mb(long bytes) {
        return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
    }

    private void settings() {
        final String[] keys = {"resume", "wifi", "thumbs", "background"};
        final boolean[] defs = {true, false, true, true};
        boolean[] now = new boolean[keys.length];
        for (int i = 0; i < keys.length; i++) now[i] = on(keys[i], defs[i]);
        new AlertDialog.Builder(this)
                .setTitle("الإعدادات")
                .setMultiChoiceItems(new String[]{"متابعة من حيث توقفت", "التنزيل عبر Wi-Fi فقط (للتنزيلات الجديدة)",
                        "عرض الصور المصغرة", "استمرار الصوت في الخلفية"}, now,
                        (d, i, value) -> prefs.edit().putBoolean(keys[i], value).apply())
                .setPositiveButton("تم", null)
                .setOnDismissListener(d -> refresh())
                .show();
    }

    @SuppressWarnings("deprecation")
    private View thumb(File f) {
        android.widget.ImageView image = new android.widget.ImageView(this);
        image.setLayoutParams(new LinearLayout.LayoutParams(-1, (int) (150 * getResources().getDisplayMetrics().density)));
        final String key = f.getName();
        if (thumbs.containsKey(key)) {
            image.setImageBitmap(thumbs.get(key));
        } else {
            pool.execute(() -> {
                android.graphics.Bitmap bmp = android.media.ThumbnailUtils.createVideoThumbnail(
                        f.getAbsolutePath(), android.provider.MediaStore.Video.Thumbnails.MINI_KIND);
                h.post(() -> {
                    thumbs.put(key, bmp);
                    image.setImageBitmap(bmp);
                });
            });
        }
        image.setOnClickListener(v -> play(f));
        return image;
    }

    private void rename(File f) {
        EditText field = new EditText(this);
        field.setText(f.getName().replaceAll(" \\d+\\.mp4$", ""));
        new AlertDialog.Builder(this)
                .setTitle("إعادة التسمية")
                .setView(field)
                .setPositiveButton("حفظ", (d, w) -> {
                    String name = field.getText().toString().replaceAll("[\\\\/:*?\"<>|#%\\s]+", " ").trim();
                    if (name.length() > 60) name = name.substring(0, 60);
                    if (name.isEmpty()) return;
                    File to = new File(dir(), name + " " + System.currentTimeMillis() + ".mp4");
                    int saved = prefs.getInt("pos:" + f.getName(), 0);
                    if (f.renameTo(to)) {
                        prefs.edit().remove("pos:" + f.getName()).putInt("pos:" + to.getName(), saved).apply();
                        selected.remove(f);
                        refresh();
                    } else {
                        toast("تعذّرت إعادة التسمية");
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void savePosition() {
        if (current == null) return;
        int pos = video.getCurrentPosition();
        if (pos > 0) prefs.edit().putInt("pos:" + current.getName(), pos).apply();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (wasPlaying && current != null && on("background", true) && !isFinishing() && !isChangingConfigurations()) {
            Intent i = new Intent(this, OfflineAudioService.class).setAction("play")
                    .putExtra("path", current.getAbsolutePath()).putExtra("pos", lastPos);
            try {
                if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                else startService(i);
            } catch (Exception ignored) { }
        }
        wasPlaying = false;
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (current == null) return;
        OfflineAudioService s = OfflineAudioService.active;
        if (s != null && s.path == null) {
            current = null;
            stopPlayer();
        } else {
            video.seekTo(s != null ? s.position() : prefs.getInt("pos:" + current.getName(), lastPos));
            if (s != null && s.playing()) video.start();
        }
        if (s != null) stopService(new Intent(this, OfflineAudioService.class));
    }

    private void play(File f) {
        stopService(new Intent(this, OfflineAudioService.class));
        current = f;
        root.setVisibility(View.GONE);
        player.setVisibility(View.VISIBLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        MediaController mc = new MediaController(this);
        mc.setAnchorView(player);
        video.setMediaController(mc);
        video.setVideoPath(f.getAbsolutePath());
        video.requestFocus();
        int saved = prefs.getInt("pos:" + f.getName(), 0);
        if (on("resume", true) && saved > 0) video.seekTo(saved);
        video.start();
    }

    private void stopPlayer() {
        savePosition();
        current = null;
        video.stopPlayback();
        player.setVisibility(View.GONE);
        root.setVisibility(View.VISIBLE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (player.getVisibility() == View.VISIBLE) stopPlayer();
        else super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Guard.onResume(this);
        refresh();
    }

    @Override
    protected void onPause() {
        h.removeCallbacks(tick);
        wasPlaying = current != null && video.isPlaying();
        lastPos = current != null ? video.getCurrentPosition() : 0;
        savePosition();
        if (wasPlaying) video.pause();
        Guard.onPause();
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int req, int res, Intent data) {
        if (Guard.handleResult(this, req, res)) return;
        if (req == REQ_PICK) {
            if (res == RESULT_OK && data != null && data.getData() != null) copyIn(data.getData());
            return;
        }
        super.onActivityResult(req, res, data);
    }
}
