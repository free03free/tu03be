package com.example.ytbg;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PlayerService extends Service {

    public static final String A_PLAY = "com.example.ytbg.PLAY";
    public static final String A_TOGGLE = "com.example.ytbg.TOGGLE";
    public static final String A_REW = "com.example.ytbg.REW";
    public static final String A_FWD = "com.example.ytbg.FWD";
    public static final String A_SEEKF = "com.example.ytbg.SEEKF"; // قفز بالنقر على جزء من شريط الإشعار
    public static final String A_MINB = "com.example.ytbg.MINB"; // −1 دقيقة
    public static final String A_MINF = "com.example.ytbg.MINF"; // +1 دقيقة
    /** عدد أجزاء شريط الإشعار (يضبطه المستخدم من الإعدادات، 5 إلى 60). */
    private static final int[] SEG_IDS = {R.id.n_s0, R.id.n_s1, R.id.n_s2, R.id.n_s3, R.id.n_s4, R.id.n_s5, R.id.n_s6, R.id.n_s7, R.id.n_s8, R.id.n_s9, R.id.n_s10, R.id.n_s11, R.id.n_s12, R.id.n_s13, R.id.n_s14, R.id.n_s15, R.id.n_s16, R.id.n_s17, R.id.n_s18, R.id.n_s19, R.id.n_s20, R.id.n_s21, R.id.n_s22, R.id.n_s23, R.id.n_s24, R.id.n_s25, R.id.n_s26, R.id.n_s27, R.id.n_s28, R.id.n_s29, R.id.n_s30, R.id.n_s31, R.id.n_s32, R.id.n_s33, R.id.n_s34, R.id.n_s35, R.id.n_s36, R.id.n_s37, R.id.n_s38, R.id.n_s39, R.id.n_s40, R.id.n_s41, R.id.n_s42, R.id.n_s43, R.id.n_s44, R.id.n_s45, R.id.n_s46, R.id.n_s47, R.id.n_s48, R.id.n_s49, R.id.n_s50, R.id.n_s51, R.id.n_s52, R.id.n_s53, R.id.n_s54, R.id.n_s55, R.id.n_s56, R.id.n_s57, R.id.n_s58, R.id.n_s59};
    private int segCount() {
        int v = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("seg_count", 20);
        return Math.max(5, Math.min(60, v));
    }
    public static final String A_STOP = "com.example.ytbg.STOP";
    public static final String A_VIDEO = "com.example.ytbg.VIDEO";
    public static final String A_SEEK = "com.example.ytbg.SEEK";
    public static final String A_SPEED = "com.example.ytbg.SPEED";
    public static final String A_SLEEP = "com.example.ytbg.SLEEP";
    public static final String A_MINI = "com.example.ytbg.MINI";
    public static final String A_NEXT = "com.example.ytbg.NEXT";
    public static final String A_STOPAFTER = "com.example.ytbg.STOPAFTER";
    public static final String A_PREV = "com.example.ytbg.PREV";
    public static final String A_LISTOPT = "com.example.ytbg.LISTOPT";
    public static final String EXTRA_VALUE = "value";
    public static final String PREFS = "ytbg_prefs";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_START = "start";

    private static final String CH = "yt_bg";
    private static final int NOTIF_ID = 1;
    /* Fixed HTTPS origin for the generated document. It is not a user supplied URL. */
    private static final String BASE = "https://example.com";
    private static final Pattern ID11 = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final Pattern PATH_ID =
            Pattern.compile("^/(?:shorts|embed|live|v)/([A-Za-z0-9_-]{11})(?:[/?#].*)?$");

    private static final Set<String> YT_HOSTS = new HashSet<>(Arrays.asList(
            "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com",
            "youtu.be", "www.youtu.be", "youtube-nocookie.com", "www.youtube-nocookie.com"));

    /* Top-level navigation is restricted to known YouTube/Google infrastructure. */
    private static final String[] NAV_SUFFIXES = {
            "youtube.com", "youtube-nocookie.com", "gstatic.com",
            "ytimg.com", "googlevideo.com", "googleapis.com"};
    private static final Set<String> NAV_EXACT = new HashSet<>(Arrays.asList(
            "google.com", "www.google.com", "consent.google.com"));

    private static final String[] RESOURCE_SUFFIXES = {
            "youtube.com", "youtube-nocookie.com", "ytimg.com",
            "googlevideo.com", "googleapis.com", "gstatic.com", "googleusercontent.com"};

    /** Returns an 11-character video ID only for a strict HTTPS YouTube URL. */
    public static String parseVideoId(String url) {
        if (url == null || url.length() > 2048) return null;
        try {
            Uri u = Uri.parse(url.trim());
            if (!"https".equalsIgnoreCase(u.getScheme())) return null;
            String host = u.getHost();
            if (host == null) return null;
            host = host.toLowerCase(Locale.US);
            if (!YT_HOSTS.contains(host)) return null;

            if (host.equals("youtu.be") || host.equals("www.youtu.be")) {
                String seg = u.getPathSegments().isEmpty() ? "" : u.getPathSegments().get(0);
                return ID11.matcher(seg).matches() ? seg : null;
            }

            String v = u.getQueryParameter("v");
            if (v != null && ID11.matcher(v).matches()) return v;
            String path = u.getEncodedPath();
            if (path != null) {
                Matcher m = PATH_ID.matcher(path);
                if (m.matches()) return m.group(1);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /* قوائم تشغيل مدعومة في المشغّل المدمج: PL (عادية)، UU (تحميلات قناة)، FL، OLAK5uy_ (ألبومات).
       قوائم "المزيج" RD وقوائم الإعجاب/المشاهدة لاحقًا LL/WL لا تعمل في التضمين فتُتجاهل. */
    private static final Pattern LIST_ID =
            Pattern.compile("^(?:PL|UU|FL|OLAK5uy_)[A-Za-z0-9_-]{10,60}$");
    private static final Pattern CHANNEL_PATH =
            Pattern.compile("^/channel/UC([A-Za-z0-9_-]{22})(?:[/?#].*)?$");

    private static Uri ytUri(String url) {
        if (url == null || url.length() > 2048) return null;
        try {
            Uri u = Uri.parse(url.trim());
            if (!"https".equalsIgnoreCase(u.getScheme())) return null;
            String host = u.getHost();
            if (host == null || !YT_HOSTS.contains(host.toLowerCase(Locale.US))) return null;
            return u;
        } catch (Exception e) {
            return null;
        }
    }

    /** يعيد معرّف قائمة تشغيل صالحًا من رابط قائمة، أو من رابط قناة بصيغة /channel/UC… (قائمة التحميلات)، وإلا null. */
    public static String parseListId(String url) {
        Uri u = ytUri(url);
        if (u == null) return null;
        try {
            String l = u.getQueryParameter("list");
            if (l != null && LIST_ID.matcher(l).matches()) return l;
            String path = u.getEncodedPath();
            if (path != null) {
                Matcher m = CHANNEL_PATH.matcher(path);
                if (m.matches()) return "UU" + m.group(1);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** هل الرابط فيديو أو قائمة تشغيل أو قناة قابلة للتشغيل؟ */
    public static boolean isPlayable(String url) {
        return parseVideoId(url) != null || parseListId(url) != null || parseFbUrl(url) != null;
    }

    // ---------- دعم فيديو فيسبوك (روابط عامة فقط، عبر مشغّل التضمين الرسمي) ----------
    private static final Set<String> FB_HOSTS = new HashSet<>(Arrays.asList(
            "facebook.com", "www.facebook.com", "m.facebook.com", "web.facebook.com", "fb.watch"));
    private static final String[] FB_RES_SUFFIXES = {"facebook.com", "facebook.net", "fbcdn.net", "fbsbx.com"};

    /** وضع فيسبوك الحالي: يوسّع قائمة النطاقات المسموحة داخل نافذة الخدمة فقط أثناء التشغيل. */
    static volatile boolean fbMode = false;

    /** يعيد رابط https لفيديو فيسبوك صالح كما هو، وإلا null. */
    public static String parseFbUrl(String url) {
        if (url == null || url.length() > 2048) return null;
        try {
            Uri u = Uri.parse(url.trim());
            if (!"https".equalsIgnoreCase(u.getScheme())) return null;
            String h = u.getHost();
            if (h == null) return null;
            h = h.toLowerCase(Locale.US);
            if (!FB_HOSTS.contains(h)) return null;
            String p = u.getPath() == null ? "" : u.getPath();
            if (h.equals("fb.watch")) return p.length() > 1 ? url.trim() : null;
            boolean ok = p.startsWith("/watch") || p.startsWith("/reel/") || p.startsWith("/share/v/")
                    || p.startsWith("/share/r/") || p.startsWith("/video.php") || p.contains("/videos/");
            return ok ? url.trim() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String fbEmbedUrl(String fbUrl) {
        try {
            return "https://www.facebook.com/plugins/video.php?href=" + java.net.URLEncoder.encode(fbUrl, "UTF-8")
                    + "&show_text=false&autoplay=true&mute=0&allowfullscreen=false";
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean fbHost(Uri u) {
        if (!fbMode || u == null || !"https".equalsIgnoreCase(u.getScheme())) return false;
        String h = u.getHost();
        if (h == null) return false;
        h = h.toLowerCase(Locale.US);
        for (String x : FB_RES_SUFFIXES) {
            if (h.equals(x) || h.endsWith("." + x)) return true;
        }
        return h.equals("fb.watch");
    }

    /** يحوّل عنصر <video> في صفحة فيسبوك إلى كائن player بنفس واجهة مشغّل يوتيوب، فتعمل بقية الأوامر كما هي. */
    private static final String FB_SHIM =
            "(function(){try{"
            + "function iso(){try{if(location.pathname.indexOf('/plugins/')===0||document.body.getAttribute('data-own'))return;var d=document;"
            + "if(!d.getElementById('__ytbgfit')){var st=d.createElement('style');st.id='__ytbgfit';"
            + "st.textContent='html,body{background:#000!important;overflow:hidden!important}*{visibility:hidden!important}video{visibility:visible!important}';"
            + "d.head.appendChild(st);}}catch(x){}}"
            + "function fit(v){try{if(location.pathname.indexOf('/plugins/')===0||document.body.getAttribute('data-own'))return;var d=document;iso();"
            + "var b=d.body;b.style.transform='none';v.scrollIntoView({block:'center',inline:'center'});"
            + "var r=v.getBoundingClientRect(),W=window.innerWidth,H=window.innerHeight;"
            + "if(r.width<20||r.height<20)return;var k=Math.min(W/r.width,H/r.height);"
            + "b.style.transformOrigin='0 0';"
            + "b.style.transform='translate('+((W-r.width*k)/2-r.left*k)+'px,'+((H-r.height*k)/2-r.top*k)+'px) scale('+k+')';"
            + "}catch(x){}}"
            + "function byId(){var m=location.href.match(new RegExp('(?:reel|videos?)/([0-9]{6,})|[?&]v=([0-9]{6,})'));"
            + "var id=m&&(m[1]||m[2]);if(!id)return null;"
            + "var as=document.querySelectorAll('a[href]');"
            + "for(var i=0;i<as.length;i++){if((as[i].href||'').indexOf(id)<0)continue;var e=as[i];"
            + "for(var j=0;j<14&&e&&e!==document.body;j++){e=e.parentElement;if(!e)break;"
            + "var c=e.querySelectorAll('video');if(c.length===1)return c[0];if(c.length>1)break;}}"
            + "return null;}"
            + "function heur(){var vs=[].slice.call(document.querySelectorAll('video'));if(!vs.length)return null;"
            + "if(vs.length===1)return vs[0];"
            + "var best=null,ba=-1,W=window.innerWidth,H=window.innerHeight;"
            + "for(var i=0;i<vs.length;i++){var r=vs[i].getBoundingClientRect();"
            + "var w=Math.max(0,Math.min(r.right,W)-Math.max(r.left,0)),h=Math.max(0,Math.min(r.bottom,H)-Math.max(r.top,0));"
            + "if(w*h>ba){ba=w*h;best=vs[i];}}"
            + "return best||vs[0];}"
            + "function build(v,matched){"
            + "window.lastError=0;var P={__fb:1,__v:v,__id:matched?1:0};"
            + "P.getPlayerState=function(){if(v.ended)return 0;if(v.paused)return 2;if(v.readyState<3)return 3;return 1;};"
            + "P.getCurrentTime=function(){return v.currentTime||0;};"
            + "P.getDuration=function(){return isFinite(v.duration)?v.duration:0;};"
            + "P.getVideoLoadedFraction=function(){try{var d=v.duration;return d>0&&v.buffered.length?v.buffered.end(v.buffered.length-1)/d:0;}catch(x){return 0;}};"
            + "P.seekTo=function(t){try{v.currentTime=t;}catch(x){}};"
            + "P.playVideo=function(){var p=v.play();if(p&&p.catch)p.catch(function(){});};"
            + "P.pauseVideo=function(){v.pause();};"
            + "P.setPlaybackRate=function(r){v.playbackRate=r;};P.getPlaybackRate=function(){return v.playbackRate;};"
            + "P.setVolume=function(x){v.volume=Math.max(0,Math.min(1,x/100));};P.getVolume=function(){return Math.round(v.volume*100);};"
            + "P.setLoop=function(b){v.loop=!!b;};"
            + "P.getVideoData=function(){var t=(document.title||'').trim();return {video_id:'',title:(t&&!/^facebook$/i.test(t))?t:''};};"
            + "['setPlaybackQuality','setPlaybackQualityRange','unloadModule','setOption','setShuffle','nextVideo','previousVideo','playVideoAt','stopVideo'].forEach(function(n){P[n]=function(){};});"
            + "P.getPlaylist=function(){return [];};P.getPlaylistIndex=function(){return -1;};"
            + "v.defaultMuted=false;v.removeAttribute('muted');"
            + "v.addEventListener('volumechange',function(){if(v.muted)v.muted=false;});"
            + "v.addEventListener('play',function(){if(v.muted)v.muted=false;});"
            + "window.player=P;v.muted=false;P.playVideo();fit(v);}"
            + "iso();var O=window.player;"
            + "if(O&&O.__fb&&document.contains(O.__v)){"
            + "if(!O.__id){var t=byId();if(t){if(t!==O.__v){O.__v.pause();build(t,true);return;}O.__id=1;}}"
            + "if(O.__v.muted)O.__v.muted=false;fit(O.__v);return;}"
            + "var q=byId();var v=q||heur();if(!v)return;build(v,!!q);"
            + "}catch(e){}})()";

    /** رابط قناة بصيغة @اسم أو /c/ أو /user/: لا يمكن تحويله بدون جلب الصفحة، فنشرح للمستخدم السبب. */
    public static boolean isUnresolvedChannel(String url) {
        Uri u = ytUri(url);
        if (u == null) return false;
        String path = u.getEncodedPath();
        return path != null && (path.startsWith("/@") || path.startsWith("/c/") || path.startsWith("/user/"));
    }

    static boolean navAllowed(Uri u) {
        if (u == null || !"https".equalsIgnoreCase(u.getScheme())) return false;
        String h = u.getHost();
        if (h == null) return false;
        h = h.toLowerCase(Locale.US);
        if (NAV_EXACT.contains(h)) return true;
        for (String s : NAV_SUFFIXES) {
            if (h.equals(s) || h.endsWith("." + s)) return true;
        }
        return fbHost(u);
    }

    /** نطاقات تسجيل الدخول إلى حساب جوجل/يوتيوب (تُستخدم في BrowserActivity فقط). */
    static boolean navAllowedBrowser(Uri u) {
        if (navAllowed(u)) return true;
        if (u == null || !"https".equalsIgnoreCase(u.getScheme())) return false;
        String h = u.getHost();
        if (h == null) return false;
        h = h.toLowerCase(Locale.US);
        return h.equals("accounts.google.com") || h.startsWith("accounts.google.")
                || h.equals("accounts.youtube.com")
                || h.equals("myaccount.google.com");
    }

    private static boolean resourceAllowed(Uri u) {
        if (u == null || !"https".equalsIgnoreCase(u.getScheme())) return false;
        String h = u.getHost();
        if (h == null) return false;
        h = h.toLowerCase(Locale.US);
        for (String s : RESOURCE_SUFFIXES) {
            if (h.equals(s) || h.endsWith("." + s)) return true;
        }
        return fbHost(u);
    }

    /*
     * Security design:
     * - No addJavascriptInterface(): untrusted web content gets no Java/Android bridge.
     * - Android reads player state using evaluateJavascript() only.
     * - The page itself contains only a fixed YouTube IFrame API URL and a validated ID.
     */
    private static final String HTML =
            "<!DOCTYPE html><html><head>"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
            + "<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{width:100%;height:100%}</style>"
            + "</head><body><div id=\"p\"></div>"
            + "<script src=\"https://www.youtube.com/iframe_api\"></script>"
            + "<script>"
            + "var player=null,lastError=0,lastState=-2;window.__vcState='';"
            + "window.addEventListener('message',function(e){if(String(e.origin).indexOf('https://www.youtube')!==0)return;"
            + "var d=e.data;if(typeof d==='string'&&/^ytbgA:(ok|suspended|noctx|err|novideo)$/.test(d))window.__vcState=d.slice(6);});"
            // منع ظهور الترجمة (CC) تلقائيًا: يوتيوب يفعّلها من تفضيلات الحساب/الجلسة، فنُطفئها عند كل فيديو جديد
            + "var lastVid='',ccIv=null;"
            // سقف الجودة للصبيب الضعيف: 0 = بلا سقف، وإلا tiny/small ويُعاد تطبيقه لأن يوتيوب قد يتجاهله
            + "var LQ='__LQ__';"
            + "function lq(){if(!LQ||!player)return;try{player.setPlaybackQualityRange(LQ,LQ);}catch(x){}"
            + "try{player.setPlaybackQuality(LQ);}catch(x){}}"
            + "setInterval(lq,3000);"
            // وضع 2G: تخزين مسبق. نوقف عند نفاد المخزّن ونستأنف حين يتجمّع نحو 30 ثانية، بدل التقطيع المستمر
            + "var PB=__PB__,BUF=__BUF__,pbW=0,pbT=0,pbG=0;"
            + "function pb(){if(!PB||!player)return;try{var d=player.getDuration(),c=player.getCurrentTime();"
            + "if(!(d>0))return;var f=player.getVideoLoadedFraction(),a=f*d-c,s=player.getPlayerState(),n=Date.now();"
            + "if(pbW){if(s===1&&n-pbT>1500){pbW=0;pbG=n+15000;}"
            + "else if(a>=BUF||f>=0.995){pbW=0;player.playVideo();}}"
            + "else if((s===3||(s===1&&a<3))&&n>pbG){pbW=1;pbT=n;player.pauseVideo();}}catch(x){}}"
            + "setInterval(pb,1000);"
            + "function nocc(){if(!__NOCC__||!player)return;"
            + "try{player.unloadModule('captions');}catch(x){}"
            + "try{player.setOption('captions','track',{});}catch(x){}}"
            + "function ccBurst(){if(!__NOCC__)return;if(ccIv)clearInterval(ccIv);var n=0;"
            + "ccIv=setInterval(function(){nocc();if(++n>24){clearInterval(ccIv);ccIv=null;}},500);}"
            + "function ccCheck(){if(!__NOCC__||!player)return;try{var d=player.getVideoData&&player.getVideoData();"
            + "var id=d&&d.video_id;if(id&&id!==lastVid){lastVid=id;ccBurst();}}catch(x){}}"
            + "function onYouTubeIframeAPIReady(){"
            + " player=new YT.Player('p',{width:'100%',height:'100%',__VID__"
            + " playerVars:{__LIST__autoplay:1,playsinline:1,controls:0,fs:0,rel:0,iv_load_policy:3,cc_load_policy:0,start:__START__,origin:'https://example.com'},"
            + " events:{onReady:function(e){var t=e.target;ccBurst();lq();"
            + " if(__LP__){try{t.setLoop(true);}catch(x){}}"
            + " if(__SH__){try{t.setShuffle(true);}catch(x){}}"
            + " t.playVideo();"
            + " if(__RESH__){setTimeout(function(){try{t.playVideoAt(0);}catch(x){}},800);}},"
            + " onStateChange:function(e){lastState=e.data;ccCheck();lq();},"
            + " onError:function(e){lastError=e.data;}}});"
            + "}"
            + "</script></body></html>";

    public static volatile boolean active = false;
    public static volatile boolean playingNow = false;
    public static volatile String title = "";
    public static volatile int pos = 0;
    public static volatile int dur = 0;

    private WebView web;
    private boolean playing = false;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Handler poll = new Handler(Looper.getMainLooper());
    private NotificationManager nm;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wl;
    public static volatile boolean stopAfter = false; // إيقاف بعد انتهاء الفيديو الحالي
    private String curId = null;
    private String loggedId = null; // آخر فيديو سُجّل في السجل
    private String curList = null;            // معرّف قائمة التشغيل الحالية (أو null لفيديو مفرد)
    private boolean listLoop = false;
    private int errStreak = 0;
    public static volatile boolean listMode = false;
    public static volatile int plIndex = -1;
    public static volatile int plCount = 0;
    private int saveTick = 0;
    public static volatile long sleepAt = 0; // وقت (elapsedRealtime) إيقاف مؤقت النوم، 0 = معطّل
    private final Runnable sleepRun = new Runnable() {
        @Override
        public void run() {
            shutdown();
        }
    };
    private int lastError = 0;
    private int lastState = -2;

    private final Runnable statePoll = new Runnable() {
        @Override
        public void run() {
            if (web == null) return;
            if (fbMode) {
                web.evaluateJavascript(FB_SHIM, null);
                fbDiag++;
                if ((fbDiag == 10 || fbDiag == 25) && !playingNow) {
                    web.evaluateJavascript(
                            "(function(){var v=document.querySelector('video');if(!v)return 'لا يوجد عنصر فيديو';var e=v.error;"
                                    + "return 'rs='+v.readyState+' ns='+v.networkState+' paused='+v.paused+' muted='+v.muted+' t='+Math.round(v.currentTime)"
                                    + "+(e?(' err='+e.code+(e.message?(':'+e.message):'')):'')+' host='+((v.currentSrc||'').split('/')[2]||'-');})()",
                            val -> Toast.makeText(PlayerService.this, "فحص الفيديو: " + val, Toast.LENGTH_LONG).show());
                }
                // إن لم يظهر عنصر فيديو خلال ~12 ثانية من مشغّل التضمين، نجرّب فتح الرابط الأصلي نفسه (يفيد مع fb.watch)
                if (!playerReady && fbOrig != null) {
                    fbWait++;
                    if (!fbFallbackDone && fbWait >= 5) {
                        fbFallbackDone = true;
                        fbWait = 0;
                        web.loadUrl(fbOrig);
                    } else if (fbFallbackDone && fbWait >= 40) {
                        fbOrig = null;
                        Toast.makeText(PlayerService.this, "تعذّر تشغيل الفيديو (قد يكون خاصًا أو يتطلب تسجيل دخول)", Toast.LENGTH_LONG).show();
                        shutdown();
                        return;
                    }
                }
            }
            web.evaluateJavascript(
                    "(function(){try{if(!player)return JSON.stringify({ready:false});" +
                    "return JSON.stringify({ready:true,s:player.getPlayerState()," +
                    "c:player.getCurrentTime(),d:player.getDuration(),"
                    + "pi:(player.getPlaylistIndex?player.getPlaylistIndex()|0:-1),"
                    + "pn:((player.getPlaylist&&player.getPlaylist())||[]).length,"
                    + "v:(player.getVideoData()||{}).video_id||''," +
                    "t:(player.getVideoData()||{}).title||'',e:lastError||0});}" +
                    "catch(e){return JSON.stringify({ready:false});}})()",
                    value -> handlePoll(value));
            poll.postDelayed(this, getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("perf", false) ? 2000 : 1000);
        }
    };

    private boolean listHasMore() {
        if (curList == null) return false;
        if (listLoop && plCount > 0) return true;
        return plIndex >= 0 && plIndex < plCount - 1;
    }

    /** يعزل الأرقام/الأوقات كنص من اليسار لليمين حتى لا ينعكس ترتيبها داخل جملة عربية */
    public static String ltr(String x) {
        return "\u202A" + x + "\u202C";
    }

    /** مفرد/مثنى/جمع صحيح للدقائق بالعربية (بعد حرف الجر) */
    public static String arMinutes(int n) {
        if (n == 1) return "دقيقة";
        if (n == 2) return "دقيقتين";
        if (n >= 3 && n <= 10) return ltr(String.valueOf(n)) + " دقائق";
        return ltr(String.valueOf(n)) + " دقيقة";
    }

    public static String fmt(int ms) {
        int s = Math.max(0, ms / 1000);
        int h = s / 3600;
        int m = (s % 3600) / 60;
        int sec = s % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, sec);
        return String.format(Locale.US, "%d:%02d", m, sec);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                    CH, "تشغيل في الخلفية", NotificationManager.IMPORTANCE_LOW));
        }
        PowerManager pm = getSystemService(PowerManager.class);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ytbg:play");
        wake.setReferenceCounted(false);
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        wl = wm.createWifiLock(WifiManager.WIFI_MODE_FULL, "ytbg");
        wl.setReferenceCounted(false);
        active = true;
        if (RemoteControl.enabled(this)) {
            remote = new RemoteControl(this, "ytbg-service", cmd -> ui.post(() -> onRemote(cmd)));
            // سحب شريط التقدّم من لوحة وسائط النظام / شاشة القفل / السماعة
            remote.setSeekListener(ms -> ui.post(() -> {
                if (web == null) return;
                js("player && player.seekTo(" + (Math.max(0, ms) / 1000) + ",true)");
                pos = (int) Math.max(0, ms);
                lastNotifyAt = 0;
                refresh();
            }));
        }
    }

    // ---------- ريموت بلوتوث / أزرار السماعة (MediaSession) ----------
    private RemoteControl remote;
    private String annFrom = null;     // الفيديو قبل التبديل بالريموت (لإعلان العنوان الجديد بوضوح)
    private long annAt = 0;

    private void onRemote(int cmd) {
        if (web == null) return;
        switch (cmd) {
            case RemoteControl.PLAY_PAUSE:
                js(playing ? "player && player.pauseVideo()" : "player && player.playVideo()");
                say(playing ? "\u23F8 إيقاف مؤقت" : "\u25B6 تشغيل");
                break;
            case RemoteControl.PLAY:
                js("player && player.playVideo()");
                say("\u25B6 تشغيل");
                break;
            case RemoteControl.PAUSE:
            case RemoteControl.STOP:
                js("player && player.pauseVideo()");
                say("\u23F8 إيقاف مؤقت");
                break;
            case RemoteControl.FWD:
                onStartCommand(new Intent(A_FWD), 0, 0);
                say("\u23E9 تقديم " + skipSec() + " ث");
                break;
            case RemoteControl.REW:
                onStartCommand(new Intent(A_REW), 0, 0);
                say("\u23EA ترجيع " + skipSec() + " ث");
                break;
            case RemoteControl.NEXT:
                annFrom = curId;
                annAt = SystemClock.elapsedRealtime();
                say("\u23ED جارٍ الانتقال للتالي…");
                onStartCommand(new Intent(A_NEXT), 0, 0);
                break;
            case RemoteControl.PREV:
                annFrom = curId;
                annAt = SystemClock.elapsedRealtime();
                say("\u23EE جارٍ الرجوع…");
                onStartCommand(new Intent(A_PREV), 0, 0);
                break;
        }
    }

    private Toast lastSay;

    /** رسالة قصيرة واضحة تستبدل السابقة بدل أن تتراكم. */
    private void say(String m) {
        if (lastSay != null) lastSay.cancel();
        lastSay = Toast.makeText(this, m, Toast.LENGTH_SHORT);
        lastSay.show();
    }

    /** بعد التبديل بالريموت: أعلن عنوان الفيديو الجديد فور معرفته. */
    private void announceSwitch() {
        if (annFrom == null && annAt == 0) return;
        long now = SystemClock.elapsedRealtime();
        if (now - annAt > 20000) {
            annFrom = null;
            annAt = 0;
            return;
        }
        if (curId != null && !curId.equals(annFrom) && title != null && !title.isEmpty()
                && !title.startsWith("جارٍ")) {
            say("\u25B6 " + title);
            annFrom = null;
            annAt = 0;
        }
    }

    private void updateRemote() {
        if (remote == null) return;
        remote.setMeta(title, dur);
        remote.setState(playing, pos);
        remote.setActive(true);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String a = i == null ? null : i.getAction();
        if (a == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        switch (a) {
            case A_PLAY:
                title = "جارٍ التحميل…";
                startFg();
                String url = i.getStringExtra(EXTRA_URL);
                int start = i.getIntExtra(EXTRA_START, 0);
                String vid = parseVideoId(url);
                String lst = parseListId(url);
                String fbu = (vid == null && lst == null) ? parseFbUrl(url) : null;
                if (fbu != null) {
                    pendingFb = fbu;
                    startWeb(null, null, 0);
                } else if (vid != null || lst != null) {
                    // تشغيل سريع: إن كان المشغّل جاهزًا نبدّل الفيديو داخله دون إعادة بناء الـWebView
                    if (!(vid != null && lst == null && fastSwitch(vid, start))) startWeb(vid, lst, start);
                } else {
                    Toast.makeText(this, "الرابط ليس رابط يوتيوب https صالحًا", Toast.LENGTH_LONG).show();
                    shutdown();
                }
                break;
            case A_STOP:
                shutdown();
                break;
            case A_VIDEO: {
                // زر الإشعار: إخفاء/إظهار الفيديو مع بقاء الصوت
                if (web == null) {
                    stopSelf();
                    break;
                }
                if (miniRoot != null && !miniParked) {
                    hideToBubble();
                } else {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("mini", true).apply();
                    showMini();
                }
                refresh();
                break;
            }
            case A_SEEK:
                if (web == null) {
                    stopSelf();
                } else {
                    int seconds = Math.max(0, i.getIntExtra(EXTRA_START, 0));
                    js("player && player.seekTo(" + seconds + ",true)");
                }
                break;
            case A_STOPAFTER: {
                if (web == null) {
                    stopSelf();
                    break;
                }
                stopAfter = i.getIntExtra(EXTRA_VALUE, 0) == 1;
                refresh();
                break;
            }
            case A_NEXT: {
                if (web == null) {
                    stopSelf();
                    break;
                }
                if (listHasMore()) {
                    js("player && player.nextVideo()");
                    break;
                }
                if (!playNext()) {
                    Toast.makeText(this, "لا يوجد فيديو في قائمة الانتظار", Toast.LENGTH_SHORT).show();
                }
                break;
            }
            case A_PREV: {
                if (web == null) {
                    stopSelf();
                    break;
                }
                if (curList != null && plIndex > 0) {
                    js("player && player.previousVideo()");
                } else {
                    js("player && player.seekTo(0,true)");
                }
                break;
            }
            case A_LISTOPT: {
                if (web == null) {
                    stopSelf();
                    break;
                }
                SharedPreferences lp0 = getSharedPreferences(PREFS, MODE_PRIVATE);
                listLoop = lp0.getBoolean("loop", false);
                if (curList != null) {
                    js("if(player){try{player.setShuffle(" + lp0.getBoolean("shuffle", false)
                            + ");player.setLoop(" + listLoop + ");}catch(x){}}");
                }
                break;
            }
            case A_MINI: {
                if (web == null) {
                    stopSelf();
                    break;
                }
                int mv = i.getIntExtra(EXTRA_VALUE, 1);
                if (mv == 0) {
                    parkMini();
                    if (miniRoot == null) hideMini();
                } else if (mv == 1) {
                    showMini();
                } else if (mv == 3) {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .remove("mini_x").remove("mini_y").putInt("mini_w", 160).apply();
                    if (miniRoot != null && !miniParked) {
                        resizeMini(dpx(160));
                        miniLp.x = dpx(16);
                        miniLp.y = dpx(120);
                        clampMiniPos();
                        updateMini();
                        saveMini();
                    }
                } else if (miniRoot != null && !miniParked) {
                    resizeMini(dpx(getSharedPreferences(PREFS, MODE_PRIVATE).getInt("mini_w", 160)));
                }
                break;
            }
            case A_SPEED: {
                if (web == null) {
                    stopSelf();
                    break;
                }
                applySpeed(true);
                break;
            }
            case A_SLEEP: {
                if (web == null) {
                    stopSelf();
                    break;
                }
                ui.removeCallbacks(sleepRun);
                int mins = i.getIntExtra(EXTRA_VALUE, 0);
                if (mins > 0 && mins <= 600) {
                    sleepAt = SystemClock.elapsedRealtime() + mins * 60000L;
                    ui.postDelayed(sleepRun, mins * 60000L);
                } else {
                    sleepAt = 0;
                }
                refresh();
                break;
            }
            default:
                if (web == null) {
                    stopSelf();
                    break;
                }
                if (a.equals(A_TOGGLE)) {
                    js(playing ? "player && player.pauseVideo()" : "player && player.playVideo()");
                } else if (a.equals(A_REW)) {
                    js("player && player.seekTo(Math.max(0,player.getCurrentTime()-" + skipSec() + "),true)");
                } else if (a.equals(A_FWD)) {
                    js("player && player.seekTo(player.getCurrentTime()+" + skipSec() + ",true)");
                } else if (a.equals(A_MINB)) {
                    js("player && player.seekTo(Math.max(0,player.getCurrentTime()-" + minStepSec() + "),true)");
                } else if (a.equals(A_MINF)) {
                    js("player && player.seekTo(player.getCurrentTime()+" + minStepSec() + ",true)");
                } else if (a.equals(A_SEEKF)) {
                    int sg = segCount();
                    int idx = Math.max(0, Math.min(sg - 1, i.getIntExtra(EXTRA_VALUE, 0)));
                    int sec = (int) ((long) (dur / 1000) * idx / sg);
                    js("player && player.seekTo(" + sec + ",true)");
                }
                break;
        }
        return START_NOT_STICKY;
    }

    // ---------- استئناف آخر موضع ----------
    private void savePos() {
        if (curId == null || dur <= 0) return;
        if (!getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("resume", true)) return;
        int sec = pos / 1000;
        if (pos >= dur - 15000) sec = 0; // شارف على الانتهاء: لا حاجة للاستئناف
        putPos(curId, sec);
    }

    private void putPos(String id, int sec) {
        putPos(getSharedPreferences(PREFS, MODE_PRIVATE), id, sec);
    }

    /** يحفظ موضع التوقف (ثانية) لفيديو؛ أقل من 10 ثوانٍ يعني حذف الموضع. العدد من الإعدادات (الافتراضي 300). */
    static void putPos(SharedPreferences p, String id, int sec) {
        String raw = p.getString("positions", "");
        StringBuilder sb = new StringBuilder();
        if (sec >= 10) sb.append(id).append('=').append(sec);
        int n = 1;
        int cap = Math.max(10, p.getInt("max_pos", 300));
        for (String e : raw.split(";")) {
            if (e.isEmpty() || e.startsWith(id + "=")) continue;
            if (n++ >= cap) break;
            if (sb.length() > 0) sb.append(';');
            sb.append(e);
        }
        p.edit().putString("positions", sb.toString()).apply();
    }

    private int resumeFor(String id) {
        return resumeFor(getSharedPreferences(PREFS, MODE_PRIVATE), id);
    }

    static int resumeFor(SharedPreferences p, String id) {
        if (!p.getBoolean("resume", true)) return 0;
        for (String e : p.getString("positions", "").split(";")) {
            if (e.startsWith(id + "=")) {
                try {
                    return Math.max(0, Integer.parseInt(e.substring(id.length() + 1)));
                } catch (NumberFormatException ex) {
                    return 0;
                }
            }
        }
        return 0;
    }

    /** قيمة قفز أزرار الإشعار المخصصة بالثواني (الافتراضي 60). */
    public static int minStepOf(android.content.Context c) {
        int v = c.getSharedPreferences(PREFS, MODE_PRIVATE).getInt("min_step", 60);
        return Math.max(1, Math.min(3600, v));
    }

    private int minStepSec() {
        return minStepOf(this);
    }

    /** نص عربي للقفز: ثانية/دقيقة/دقائق حسب القيمة. */
    public static String stepLabel(int sec) {
        if (sec % 60 == 0) return ltr(String.valueOf(sec / 60)) + (sec / 60 == 1 ? " دقيقة" : " د");
        return ltr(String.valueOf(sec)) + " ثانية";
    }

    private int skipSec() {
        int v = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("skip", 10);
        return (v < 5 || v > 60) ? 10 : v;
    }

    private boolean speedDone = false;

    private void applySpeed(boolean force) {
        if (!force && speedDone) return;
        speedDone = true;
        int pct = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("speed", 100);
        if (pct < 25 || pct > 200) pct = 100;
        if (pct == 100 && !force) return;
        double r = pct / 100.0;
        js("player && Math.abs(player.getPlaybackRate()-" + r + ")>0.01 && player.setPlaybackRate(" + r + ")");
    }


    // ---------- نافذة الفيديو المصغرة (اختيارية) ----------
    private WindowManager wmgr;
    private FrameLayout miniRoot;
    private WindowManager.LayoutParams miniLp;
    private View miniClose, miniGrip;
    private MiniSeek miniSeek;

    /** شريط تقدّم أسفل النافذة المصغّرة: خط رفيع دائم، واسحب عليه للتقديم والترجيع (يُنفَّذ عند رفع الإصبع). */
    private class MiniSeek extends View {
        boolean drag = false;
        float frac = 0f;
        final android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        MiniSeek(android.content.Context c) { super(c); }

        private float curFrac() {
            if (drag) return frac;
            int d = dur;
            return d > 0 ? Math.max(0f, Math.min(1f, pos / (float) d)) : 0f;
        }

        private boolean shown() {
            return getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("mini_seek", true);
        }

        private int thick() {
            return Math.max(1, Math.min(12, getSharedPreferences(PREFS, MODE_PRIVATE).getInt("mini_seek_th", 6)));
        }

        // حدود المسار داخل الإطار: {يسار، يمين، مركز عمودي من أسفل الإطار، أقصى سماكة} بالبكسل
        private float[] geo() {
            int w = getWidth();
            int rootW = miniLp != null ? miniLp.width : w + dpx(24);
            int st = tvStyle();
            int[] m = TvFrame.margins(st, rootW);
            float left = m[0], right = Math.min(w, rootW - m[2]);
            if (st <= 0 || right - left < dpx(40)) {
                return new float[]{0, w, dpx(6), dpx(12)};
            }
            float avail = m[3];
            float off = m[3] / 2f;
            if (st == 4) {
                float sh = 0.09f * rootW;
                avail = Math.max(1, m[3] - sh);
                off = sh + avail / 2f;
            }
            // هامش جانبي صغير ليبتعد الشريط عن الزوايا المدوّرة
            float pad = Math.min(avail, dpx(6));
            return new float[]{left + pad, right - pad, off, Math.max(dpx(1), avail * 0.8f)};
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            int w = getWidth(), h = getHeight();
            if (dur <= 0 || w <= 0 || !shown()) return;
            float[] g = geo();
            float f = curFrac();
            float th = Math.min(dpx(drag ? thick() + 3 : thick()), g[3]);
            float top = h - g[2] - th / 2f, bot = top + th, rad = th / 2f;
            float l = g[0], r = g[1];
            pt.setStyle(android.graphics.Paint.Style.FILL);
            pt.setColor(0x88FFFFFF);
            c.drawRoundRect(new android.graphics.RectF(l, top, r, bot), rad, rad, pt);
            pt.setColor(0xFF00BFA5);
            c.drawRoundRect(new android.graphics.RectF(l, top, l + (r - l) * f, bot), rad, rad, pt);
            if (drag) {
                float px = l + (r - l) * f;
                pt.setColor(Color.WHITE);
                c.drawCircle(px, (top + bot) / 2f, Math.max(th, dpx(7)), pt);
                String s = fmt((int) (f * dur)) + " / " + fmt(dur);
                pt.setTextSize(dpx(11));
                pt.setTextAlign(android.graphics.Paint.Align.CENTER);
                float x = Math.max(dpx(40), Math.min(w - dpx(40), px));
                pt.setColor(0xCC000000);
                c.drawRect(x - dpx(42), top - dpx(22), x + dpx(42), top - dpx(5), pt);
                pt.setColor(Color.WHITE);
                c.drawText(s, x, top - dpx(9), pt);
            }
        }

        private float fracOf(float x) {
            float[] g = geo();
            float span = Math.max(1f, g[1] - g[0]);
            return Math.max(0f, Math.min(1f, (x - g[0]) / span));
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (dur <= 0 || getWidth() <= 0 || !shown()) return false;
            float f = fracOf(e.getX());
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                    ui.removeCallbacks(hideMiniCtl);
                    drag = true;
                    frac = f;
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    frac = f;
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                    drag = false;
                    int sec = (int) (f * (dur / 1000f));
                    pos = sec * 1000;
                    js("player && player.seekTo(" + sec + ",true)");
                    invalidate();
                    flashMiniCtl();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    drag = false;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }
    }
    // الفيديو "مركون": النافذة موجودة بحجم 1×1 بكسل ليبقى الـWebView متصلًا فيستمر الصوت
    private boolean miniParked = false;
    private final Runnable hideMiniCtl = () -> setMiniCtl(false);

    private void setMiniCtl(boolean show) {
        int vis = show ? View.VISIBLE : View.INVISIBLE;
        if (miniClose != null) miniClose.setVisibility(vis);
        if (miniGrip != null) miniGrip.setVisibility(vis);
    }

    // إظهار الأزرار مؤقتًا ثم إخفاؤها تلقائيًا
    private void flashMiniCtl() {
        setMiniCtl(true);
        ui.removeCallbacks(hideMiniCtl);
        ui.postDelayed(hideMiniCtl, 2500);
    }

    private int dpx(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** يفحص بعد بدء التشغيل هل بدأ عزل الكلام داخل المشغّل، ويخبر المستخدم بالحالة. */
    private void voiceCheck(final WebView w, final int attempt) {
        if (web == null || w != web) return;
        w.evaluateJavascript("window.__vcState||''", val -> {
            if (web == null || w != web) return;
            String st = val == null ? "" : val.replace("\"", "");
            if (st.equals("ok")) {
                Toast.makeText(this, "عزل الكلام يعمل \u2713", Toast.LENGTH_SHORT).show();
                return;
            }
            if (st.equals("suspended") && attempt == 1) {
                // المتصفح يمنع بدء الصوت المعالج بلا لمسة: نرسل لمسة واحدة ثم نعيد التشغيل إن توقف
                try {
                    long t = SystemClock.uptimeMillis();
                    MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 320f, 180f, 0);
                    MotionEvent u = MotionEvent.obtain(t + 40, t + 40, MotionEvent.ACTION_UP, 320f, 180f, 0);
                    w.dispatchTouchEvent(d);
                    w.dispatchTouchEvent(u);
                    d.recycle();
                    u.recycle();
                    ui.postDelayed(() -> js("try{player.playVideo();}catch(e){}"), 600);
                } catch (Throwable ignored) { }
            }
            if (attempt < 3) {
                ui.postDelayed(() -> voiceCheck(w, attempt + 1), 4000);
                return;
            }
            String why = st.isEmpty() ? "لم يصل السكربت للمشغّل" : st.equals("suspended") ? "المتصفح منع بدء الصوت المعالج"
                    : st.equals("novideo") ? "لم يُعثر على عنصر الفيديو" : st.equals("noctx") ? "WebView لا يدعم معالجة الصوت" : "خطأ أثناء التهيئة";
            Toast.makeText(this, "تعذّر عزل الكلام: " + why + " [" + (st.isEmpty() ? "-" : st) + "]", Toast.LENGTH_LONG).show();
        });
    }

    private void layoutOffscreen() {
        if (web == null) return;
        web.measure(640, 360);
        web.layout(0, 0, 640, 360);
    }

    private int clampMiniW(int w) {
        int max = Math.min(getResources().getDisplayMetrics().widthPixels, dpx(520));
        return Math.max(dpx(56), Math.min(max, w));
    }

    // ---------- إطار التلفاز حول النافذة المصغّرة ----------
    private TvFrame miniFrame;

    private int tvStyle() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getInt("mini_frame", TvFrame.DEFAULT);
    }

    /** ارتفاع النافذة لعرض معيّن: فيديو 16:9 + هوامش إطار التلفاز المختار. */
    private int miniH(int w) {
        return TvFrame.height(tvStyle(), w);
    }

    private FrameLayout.LayoutParams webLp(int w) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        int[] m = TvFrame.margins(tvStyle(), w);
        lp.setMargins(m[0], m[1], m[2], m[3]);
        return lp;
    }

    /** يطبّق الشكل الحالي: خلفية النافذة، رسم الإطار، وهوامش الفيديو. */
    private void applyMiniFrame() {
        if (miniRoot == null || miniParked || web == null || miniLp == null) return;
        int s = tvStyle();
        miniRoot.setBackgroundColor(s == 0 ? Color.BLACK : Color.TRANSPARENT);
        if (miniFrame != null) miniFrame.setStyle(s);
        try {
            web.setLayoutParams(webLp(miniLp.width));
        } catch (Exception ignored) {
        }
    }

    private void clampMiniPos() {
        if (miniLp == null) return;
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        miniLp.x = Math.max(0, Math.min(sw - miniLp.width, miniLp.x));
        miniLp.y = Math.max(0, Math.min(sh - miniLp.height, miniLp.y));
    }

    private void updateMini() {
        if (miniRoot == null) return;
        try {
            wmgr.updateViewLayout(miniRoot, miniLp);
        } catch (Exception ignored) {
        }
    }

    private void saveMini() {
        if (miniLp == null) return;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt("mini_x", miniLp.x).putInt("mini_y", miniLp.y)
                .putInt("mini_w", (int) (miniLp.width / getResources().getDisplayMetrics().density))
                .apply();
    }

    private void resizeMini(int wpx) {
        if (miniLp == null || miniRoot == null || miniParked) return;
        int w = clampMiniW(wpx);
        miniLp.width = w;
        miniLp.height = miniH(w);
        applyMiniFrame();
        clampMiniPos();
        updateMini();
    }

    // ---------- فقاعة صغيرة بعد إخفاء الفيديو (الصوت يستمر) ----------
    private TextView miniBubble;
    private WindowManager.LayoutParams bubbleLp;

    private void removeBubble() {
        TextView b = miniBubble;
        miniBubble = null;
        if (b == null) return;
        try {
            wmgr.removeView(b);
        } catch (Exception ignored) {
        }
    }

    // ضغط مطول على الفيديو: يختفي الفيديو ويبقى الصوت، وتظهر فقاعة صغيرة
    private void hideToBubble() {
        if (miniRoot == null || miniLp == null || miniParked) return;
        int bx = miniLp.x, by = miniLp.y;
        parkMini();
        if (getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("bubble", false)) {
            showBubble(bx, by);
        }
        refresh();
    }

    private void showBubble(int bx, int by) {
        if (wmgr == null || miniBubble != null) return;
        final int size = dpx(36);
        final int sw = getResources().getDisplayMetrics().widthPixels;
        final int sh = getResources().getDisplayMetrics().heightPixels;
        bubbleLp = new WindowManager.LayoutParams(size, size,
                Compat.overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.TOP | Gravity.LEFT;
        bubbleLp.x = Math.max(0, Math.min(sw - size, bx));
        bubbleLp.y = Math.max(0, Math.min(sh - size, by));

        final TextView b = new TextView(this);
        b.setText("\u25B6");
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        bg.setColor(0x99000000);
        bg.setStroke(dpx(1), 0x88FFFFFF);
        b.setBackground(bg);
        b.setAlpha(0.8f);
        b.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean moved, fired;
            final Runnable lpRun = () -> {
                fired = true;
                int x = bubbleLp.x, y = bubbleLp.y;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putInt("mini_x", x).putInt("mini_y", y).apply();
                removeBubble();
                showMini();
                refresh();
            };

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        moved = false;
                        fired = false;
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = bubbleLp.x;
                        startY = bubbleLp.y;
                        ui.postDelayed(lpRun, android.view.ViewConfiguration.getLongPressTimeout());
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (fired) {
                    if (e.getActionMasked() == MotionEvent.ACTION_UP
                            || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                        fired = false;
                    }
                    return true;
                }
                        if (Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > dpx(8)) {
                            moved = true;
                            ui.removeCallbacks(lpRun);
                        }
                        if (moved) {
                            bubbleLp.x = Math.max(0, Math.min(sw - size, startX + (int) (e.getRawX() - downX)));
                            bubbleLp.y = Math.max(0, Math.min(sh - size, startY + (int) (e.getRawY() - downY)));
                            try {
                                wmgr.updateViewLayout(v, bubbleLp);
                            } catch (Exception ignored) {
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        ui.removeCallbacks(lpRun);
                        if (!fired && !moved && e.getActionMasked() == MotionEvent.ACTION_UP) {
                            Toast.makeText(PlayerService.this, "اضغط مطولًا لإظهار الفيديو", Toast.LENGTH_SHORT).show();
                        }
                        if (!fired && moved) {
                            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                    .putInt("mini_x", bubbleLp.x).putInt("mini_y", bubbleLp.y).apply();
                        }
                        return true;
                    default:
                        return true;
                }
            }
        });
        try {
            wmgr.addView(b, bubbleLp);
            miniBubble = b;
        } catch (Exception ignored) {
        }
    }

    private void showMini() {
        removeBubble();
        if (web != null && unparkMini()) return;
        if (web == null || miniRoot != null) return;
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "فعّل «السماح بالظهور فوق التطبيقات» أولًا", Toast.LENGTH_LONG).show();
            return;
        }
        if (wmgr == null) wmgr = (WindowManager) getSystemService(WINDOW_SERVICE);
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        int w = clampMiniW(dpx(p.getInt("mini_w", 160)));
        miniLp = new WindowManager.LayoutParams(w, miniH(w),
                Compat.overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        miniLp.gravity = Gravity.TOP | Gravity.LEFT;
        miniLp.x = p.getInt("mini_x", dpx(16));
        miniLp.y = p.getInt("mini_y", dpx(120));
        clampMiniPos();

        final FrameLayout root = new FrameLayout(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.setBackgroundColor(tvStyle() == 0 ? Color.BLACK : Color.TRANSPARENT);
        if (web.getParent() instanceof ViewGroup) {
            ((ViewGroup) web.getParent()).removeView(web);
        }
        root.addView(web, webLp(w));
        // إطار التلفاز فوق الفيديو وتحت طبقة اللمس
        miniFrame = new TvFrame(this);
        miniFrame.setStyle(tvStyle());
        root.addView(miniFrame, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // طبقة اللمس: سحب = تحريك، قرص بإصبعين = تغيير الحجم، نقرة = تشغيل/إيقاف
        View touch = new View(this);
        final ScaleGestureDetector sg = new ScaleGestureDetector(this,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector det) {
                        resizeMini(Math.round(miniLp.width * det.getScaleFactor()));
                        return true;
                    }
                });
        touch.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean multi, fired;
            final Runnable lpRun = () -> {
                fired = true;
                hideToBubble();
            };

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                sg.onTouchEvent(e);
                if (e.getPointerCount() > 1) {
                    multi = true;
                    ui.removeCallbacks(lpRun);
                    return true;
                }
                if (fired) return true;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        multi = false;
                        fired = false;
                        ui.removeCallbacks(hideMiniCtl);
                        setMiniCtl(false);
                        ui.postDelayed(lpRun, android.view.ViewConfiguration.getLongPressTimeout());
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = miniLp.x;
                        startY = miniLp.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!multi) {
                            if (Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > dpx(8)) {
                                ui.removeCallbacks(lpRun);
                            }
                            miniLp.x = startX + (int) (e.getRawX() - downX);
                            miniLp.y = startY + (int) (e.getRawY() - downY);
                            clampMiniPos();
                            updateMini();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        ui.removeCallbacks(lpRun);
                        if (!multi && Math.hypot(e.getRawX() - downX, e.getRawY() - downY) < dpx(8)) {
                            js(playing ? "player && player.pauseVideo()" : "player && player.playVideo()");
                            flashMiniCtl();
                        }
                        saveMini();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        ui.removeCallbacks(lpRun);
                        saveMini();
                        return true;
                    default:
                        return true;
                }
            }
        });
        root.addView(touch, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // زر الإخفاء
        TextView close = new TextView(this);
        close.setText("\u2715");
        close.setTextColor(Color.WHITE);
        close.setTextSize(11);
        close.setGravity(Gravity.CENTER);
        close.setBackgroundColor(0x66000000);
        close.setVisibility(View.INVISIBLE);
        miniClose = close;
        close.setOnClickListener(v -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("mini", false).apply();
            saveMini();
            parkMini();
            refresh();
        });
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(dpx(24), dpx(24));
        cl.gravity = Gravity.TOP | Gravity.RIGHT;
        root.addView(close, cl);

        // مقبض تغيير الحجم (الزاوية السفلية)
        TextView grip = new TextView(this);
        grip.setText("\u25E2");
        grip.setTextColor(Color.WHITE);
        grip.setTextSize(12);
        grip.setGravity(Gravity.CENTER);
        grip.setBackgroundColor(0x44000000);
        grip.setVisibility(View.INVISIBLE);
        miniGrip = grip;
        grip.setOnTouchListener(new View.OnTouchListener() {
            float downX;
            int startW;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        ui.removeCallbacks(hideMiniCtl);
                        downX = e.getRawX();
                        startW = miniLp.width;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        resizeMini(startW + (int) (e.getRawX() - downX));
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        saveMini();
                        flashMiniCtl();
                        return true;
                    default:
                        return true;
                }
            }
        });
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(dpx(24), dpx(24));
        gl.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        root.addView(grip, gl);

        MiniSeek seekBar = new MiniSeek(this);
        miniSeek = seekBar;
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dpx(48));
        sl.gravity = Gravity.BOTTOM;
        sl.rightMargin = dpx(24); // يترك مقبض تغيير الحجم
        root.addView(seekBar, sl);

        try {
            wmgr.addView(root, miniLp);
            miniRoot = root;
        } catch (Exception ex) {
            root.removeAllViews();
            layoutOffscreen();
            Toast.makeText(this, "تعذّر إظهار النافذة المصغرة", Toast.LENGTH_LONG).show();
        }
    }

    /** يخفي الفيديو دون فصل الـWebView عن النافذة، حتى لا يتوقف الصوت. */
    /**
     * WebView يتجاهل إخفاء النافذة/الواجهة فيبقى "ظاهرًا" بالنسبة لمحرك Chromium،
     * فيستمر الصوت حتى لو كانت نافذة الفيديو مخفية فعليًا.
     */
    private static class KeepAliveWebView extends WebView {
        KeepAliveWebView(android.content.Context c) {
            super(c);
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(View.VISIBLE);
        }

        @Override
        protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, View.VISIBLE);
        }
    }

    private void parkMini() {
        if (miniRoot == null || miniLp == null || miniParked || web == null) {
            return;
        }
        saveMini();
        removeBubble();
        ui.removeCallbacks(hideMiniCtl);
        setMiniCtl(false);
        try {
            web.setLayoutParams(new FrameLayout.LayoutParams(640, 360));
        } catch (Exception ignored) {
        }
        miniParked = true;
        // نافذة مخفية فعليًا (INVISIBLE) كي لا يعرض النظام إشعار «معروض فوق التطبيقات»
        try {
            miniRoot.setVisibility(View.INVISIBLE);
        } catch (Exception ignored) {
        }
        miniLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        miniLp.width = 1;
        miniLp.height = 1;
        miniLp.x = 0;
        miniLp.y = 0;
        updateMini();
    }

    private boolean unparkMini() {
        if (miniRoot == null || miniLp == null || !miniParked) return false;
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        int w = clampMiniW(dpx(p.getInt("mini_w", 160)));
        miniParked = false;
        miniRoot.setVisibility(View.VISIBLE);
        miniLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        miniLp.width = w;
        miniLp.height = miniH(w);
        miniLp.x = p.getInt("mini_x", dpx(16));
        miniLp.y = p.getInt("mini_y", dpx(120));
        clampMiniPos();
        applyMiniFrame();
        updateMini();
        return true;
    }

    private void hideMini() {
        miniParked = false;
        removeBubble();
        FrameLayout r = miniRoot;
        if (r == null) return;
        miniRoot = null;
        miniFrame = null;
        ui.removeCallbacks(hideMiniCtl);
        miniClose = null;
        miniGrip = null;
        miniSeek = null;
        try {
            wmgr.removeView(r);
        } catch (Exception ignored) {
        }
        try {
            if (web != null) r.removeView(web);
        } catch (Exception ignored) {
        }
        if (web != null) {
            layoutOffscreen();
            web.onResume();
            web.resumeTimers();
        }
    }

    /** يشغّل أول رابط صالح من قائمة الانتظار ويحذفه منها. */
    private boolean playNext() {
        savePos();
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String q = p.getString("queue", "");
        String[] items = q.isEmpty() ? new String[0] : q.split("\n");
        int idx = 0;
        String vid = null;
        String lst = null;
        String url = null;
        while (idx < items.length) {
            url = items[idx++];
            int tab = url.indexOf('\t'); // "الرابط<tab>الاسم"
            if (tab >= 0) url = url.substring(0, tab);
            vid = parseVideoId(url);
            lst = parseListId(url);
            if (vid != null || lst != null) break;
        }
        StringBuilder rest = new StringBuilder();
        for (int k = idx; k < items.length; k++) {
            if (rest.length() > 0) rest.append('\n');
            rest.append(items[k]);
        }
        p.edit().putString("queue", rest.toString()).apply();
        if (vid == null && lst == null) return false;
        title = "جارٍ التحميل…";
        startWeb(vid, lst, startOf(url));
        return true;
    }

    private static int startOf(String url) {
        try {
            Uri u = Uri.parse(url);
            String t = u.getQueryParameter("t");
            if (t == null) t = u.getQueryParameter("start");
            if (t == null || t.isEmpty() || t.length() > 12) return 0;
            if (t.matches("\\d{1,7}")) return Integer.parseInt(t);
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(?i)^(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s)?$").matcher(t);
            if (!m.matches()) return 0;
            int h = m.group(1) == null ? 0 : Integer.parseInt(m.group(1));
            int mi = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
            int se = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
            return h * 3600 + mi * 60 + se;
        } catch (Exception e) {
            return 0;
        }
    }

    private void startFg() {
        if (remote != null) remote.setActive(true);
        Notification n = build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    /** هل أنهى مشغّل اليوتيوب الحالي تحميله (يُحدَّث من استطلاع الحالة). */
    private boolean playerReady = false;

    /**
     * تبديل سريع إلى فيديو مفرد: يستعمل المشغّل الحالي (loadVideoById) بدل إنشاء WebView جديد
     * وتحميل iframe_api من جديد، فيبدأ الفيديو الجديد في أقل من ثانية والنافذة المصغّرة باقية.
     */
    private boolean fastSwitch(String id, int start) {
        if (fbMode || web == null || !playerReady || !ID11.matcher(id).matches()) return false;
        savePos();
        stopAfter = false;
        int st = start;
        if (st < 0) {
            st = resumeFor(id);
            if (st > 0) Toast.makeText(this, "استئناف من " + fmt(st * 1000), Toast.LENGTH_SHORT).show();
        }
        st = Math.max(0, st);
        curId = id;
        loggedId = null;
        curList = null;
        listMode = false;
        plIndex = -1;
        plCount = 0;
        errStreak = 0;
        saveTick = 0;
        pos = st * 1000;
        dur = 0;
        lastError = 0;
        speedDone = false;
        js("(function(){try{player.setLoop(false);}catch(x){}lastError=0;"
                + "player.loadVideoById({videoId:'" + id + "',startSeconds:" + st + "});})()");
        refresh();
        if (getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("mini", false)) showMini();
        return true;
    }

    private int fbGen = 0;
    private int fbDiag = 0;

    /** صفحة مشغّل نظيفة فيها الفيديو المشارَك وحده. */
    private void loadFbOwn(String mp4, String ttl) {
        if (ttl != null && !ttl.isEmpty()) title = ttl;
        fbFallbackDone = true;
        String page = "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}"
                + "video{width:100%;height:100%;object-fit:contain;background:#000}</style></head>"
                + "<body data-own='1'><video id='v' src='" + android.text.TextUtils.htmlEncode(mp4)
                + "' autoplay playsinline preload='auto'></video></body></html>";
        web.loadDataWithBaseURL(BASE, page, "text/html", "utf-8", null);
    }

    /** الرجوع: عرض صفحة فيسبوك نفسها وعزل الفيديو فيها. */
    private void loadFbPage(String fbUrl) {
        String eu = fbEmbedUrl(fbUrl);
        String fp = Uri.parse(fbUrl).getPath();
        boolean direct = (fp != null && (fp.startsWith("/reel/") || fp.startsWith("/share/r/"))) || FbLoginActivity.loggedIn();
        String cua = FbLoginActivity.chromeUa(this);
        if (cua != null) web.getSettings().setUserAgentString(cua);
        web.getSettings().setBlockNetworkImage(true);
        if (Build.VERSION.SDK_INT >= 26) android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        if (eu == null) { Toast.makeText(this, "رابط فيسبوك غير صالح", Toast.LENGTH_LONG).show(); shutdown(); return; }
        fbFallbackDone = direct;
        web.loadUrl(direct ? fbUrl : eu);
    }

    private String pendingFb = null;
    private String fbOrig = null;
    private int fbWait = 0;
    private boolean fbFallbackDone = false;

    private void startWeb(String id, String list, int start) {
        savePos();
        destroyWeb();
        final String fbUrl = pendingFb;
        pendingFb = null;
        fbMode = fbUrl != null;
        fbOrig = fbUrl;
        fbWait = 0;
        fbDiag = 0;
        fbFallbackDone = false;
        if (fbMode) title = "فيديو فيسبوك";
        playerReady = false;
        stopAfter = false;
        int st = start;
        if (st < 0) {
            st = id == null ? 0 : resumeFor(id);
            if (st > 0) {
                Toast.makeText(this, "استئناف من " + fmt(st * 1000), Toast.LENGTH_SHORT).show();
            }
        }
        st = Math.max(0, st);
        curId = id;
        loggedId = null;
        // تحميلات القناة (UU…) تشمل Shorts؛ عند تفعيل الإخفاء نستخدم قائمة الفيديوهات الطويلة (UULF…)
        if (list != null && list.length() == 24 && list.startsWith("UU")
                && getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("hide_shorts", true)) {
            list = "UULF" + list.substring(2);
        }
        curList = list;
        listMode = list != null;
        plIndex = -1;
        plCount = 0;
        errStreak = 0;
        SharedPreferences lprefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        listLoop = list != null && lprefs.getBoolean("loop", false);
        boolean listShuffle = list != null && lprefs.getBoolean("shuffle", false);
        saveTick = 0;
        pos = st * 1000;
        dur = 0;
        lastError = 0;
        lastState = -2;
        speedDone = false;

        web = new KeepAliveWebView(getApplicationContext());
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setGeolocationEnabled(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        if (Build.VERSION.SDK_INT >= 26) s.setSafeBrowsingEnabled(true);
        s.setSaveFormData(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);

        WebView.setWebContentsDebuggingEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) {
            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        }
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, android.os.Message resultMsg) {
                return false;
            }

            @Override
            public void onPermissionRequest(android.webkit.PermissionRequest request) {
                request.deny();
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, android.webkit.GeolocationPermissions.Callback callback) {
                callback.invoke(origin, false, false);
            }
        });
        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) ->
                Toast.makeText(PlayerService.this, "التنزيلات معطلة لأسباب أمنية", Toast.LENGTH_SHORT).show());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (r == null || r.getUrl() == null) return true;
                return r.isForMainFrame() && !navAllowed(r.getUrl());
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String sc = u == null ? null : u.getScheme();
                if (sc != null && sc.equalsIgnoreCase("https") && resourceAllowed(u)) {
                    return null;
                }
                if (sc != null && (sc.equalsIgnoreCase("data") || sc.equalsIgnoreCase("about")
                        || sc.equalsIgnoreCase("blob"))) {
                    return null;
                }
                return new WebResourceResponse("text/plain", "utf-8",
                        new ByteArrayInputStream(new byte[0]));
            }

            @Override
            public void onReceivedSslError(WebView v, android.webkit.SslErrorHandler handler, android.net.http.SslError error) {
                handler.cancel();
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                ui.post(() -> shutdown());
                return true;
            }
        });

        layoutOffscreen();
        web.onResume();
        web.resumeTimers();
        String vidJs = id == null ? "" : "videoId:'" + id + "',"; // id مطابق لـ ^[A-Za-z0-9_-]{11}$
        String listJs = list == null ? "" : "list:'" + list + "',listType:'playlist',"; // مطابق لـ LIST_ID
        String html = HTML.replace("__VID__", vidJs).replace("__LIST__", listJs)
                .replace("__START__", String.valueOf(st))
                .replace("__LP__", String.valueOf(listLoop))
                .replace("__SH__", String.valueOf(listShuffle))
                .replace("__RESH__", String.valueOf(listShuffle && id == null))
                .replace("__BUF__", String.valueOf(LowBw.bufSecs(this)))
                .replace("__PB__", String.valueOf(LowBw.level(this) >= 3))
                .replace("__LQ__", LowBw.level(this) == 0 ? "" : LowBw.quality(LowBw.level(this)))
                .replace("__NOCC__", String.valueOf(getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("cap_noauto", true)));
        // عزل الكلام في الخلفية: نحقن سكربت الصوت داخل إطار مشغّل يوتيوب نفسه (لا يمكن الوصول إليه من الصفحة الأم)
        try {
            android.content.SharedPreferences vp = getSharedPreferences(PREFS, MODE_PRIVATE);
            if (vp.getBoolean("voice_on", false)
                    && androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                int vm = Math.max(0, Math.min(1, vp.getInt("voice_mode", 0)));
                String call = BrowserActivity.AUDIO_JS.replace("%SIL%", "0").replace("%FAST%", "2")
                        .replace("%VC%", "1").replace("%MODE%", String.valueOf(vm));
                String bg = "(function(){if(window.top===window)return;setInterval(function(){"
                        + "if(window.__aInit)return;try{" + call + "}catch(e){}},1000);})();";
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web, bg,
                        new HashSet<>(Arrays.asList("https://www.youtube.com", "https://www.youtube-nocookie.com")));
            }
            else if (vp.getBoolean("voice_on", false)) {
                Toast.makeText(this, "عزل الكلام غير مدعوم في إصدار WebView على جهازك", Toast.LENGTH_LONG).show();
            }
        } catch (Throwable ignored) { }
        if (fbMode) {
            // الطريقة الجذرية: نستخرج رابط ملف الفيديو المشارَك نفسه ونشغّله في صفحة نظيفة.
            // إن فشل الاستخراج نرجع لعرض صفحة فيسبوك (التضمين أو الرابط الأصلي).
            fbFallbackDone = true; // نمنع الرجوع التلقائي أثناء الاستخراج
            final int gen = ++fbGen;
            final String target = fbUrl;
            final String wvUa = web.getSettings().getUserAgentString();
            new Thread(() -> {
                final String[] r = FbResolver.resolve(target, wvUa);
                ui.post(() -> {
                    if (gen != fbGen || web == null || !fbMode) return;
                    fbWait = 0;
                    if (r != null) loadFbOwn(r[0], r[1]);
                    else {
                        Toast.makeText(PlayerService.this, "تعذّر استخراج الفيديو " + FbResolver.lastWhy + "— جارٍ تجربة طريقة بديلة", Toast.LENGTH_LONG).show();
                        loadFbPage(target);
                    }
                });
            }, "fb-resolve").start();
        } else {
            web.loadDataWithBaseURL(BASE, html, "text/html", "utf-8", null);
        }
        if (!fbMode && getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("voice_on", false)) {
            final WebView chk = web;
            ui.postDelayed(() -> voiceCheck(chk, 0), 7000);
        }
        poll.removeCallbacksAndMessages(null);
        poll.postDelayed(statePoll, 1200);
        if (getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("mini", false)) showMini();
    }

    private void handlePoll(String value) {
        if (web == null || value == null) return;
        try {
            String x = value;
            if (x.length() >= 2 && x.charAt(0) == '"' && x.charAt(x.length() - 1) == '"') {
                x = x.substring(1, x.length() - 1)
                        .replace("\\\"", "\"")
                        .replace("\\\\", "\\");
            }
            if (!x.contains("\"ready\":true")) {
                refresh();
                return;
            }
            playerReady = true;
            int s = intField(x, "s");
            int e = intField(x, "e");
            double c = doubleField(x, "c");
            double d = doubleField(x, "d");
            String t = stringField(x, "t");

            if (curList != null) {
                plIndex = intField(x, "pi");
                plCount = intField(x, "pn");
            }
            String vNow = stringField(x, "v");
            if (ID11.matcher(vNow).matches() && !vNow.equals(curId)) {
                curId = vNow; // انتقل المشغّل لفيديو آخر داخل القائمة
                saveTick = 0;
                speedDone = false;
            }

            if (e > 0 && e != lastError) {
                lastError = e;
                fail(e);
                return;
            }
            if (s != lastState) {
                lastState = s;
                stateChanged(s);
                if (s == 0) return; // قد يكون الفيديو استُبدل بالتالي
            }
            if (c >= 0 && d >= 0 && d <= 864000) {
                pos = (int) Math.min(Integer.MAX_VALUE, c * 1000.0);
                if (miniSeek != null && !miniSeek.drag) miniSeek.invalidate();
                dur = (int) Math.min(Integer.MAX_VALUE, d * 1000.0);
            }
            if (t != null && !t.isEmpty()) {
                title = t.length() > 200 ? t.substring(0, 200) : t;
                if (!fbMode && curId != null && !curId.equals(loggedId)) {
                    loggedId = curId;
                    logHistory(curId, title);
                }
            }
            if (playing && ++saveTick % 5 == 0) savePos();
            refresh();
        } catch (Exception ignored) {
            // A transient WebView/YouTube response must not crash the service.
        }
    }

    /** يسجّل الفيديو في سجل التشغيل المحلي (الأحدث أولًا، بدون تكرار). */
    private void logHistory(String id, String ttl) {
        LibraryActivity.logHistory(getSharedPreferences(PREFS, MODE_PRIVATE), id, ttl);
    }

    private static int intField(String s, String key) {
        Matcher m = Pattern.compile("\\\"" + Pattern.quote(key) + "\\\":(-?\\d+)").matcher(s);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static double doubleField(String s, String key) {
        Matcher m = Pattern.compile("\\\"" + Pattern.quote(key) + "\\\":(-?(?:\\d+(?:\\.\\d*)?|\\.\\d+))").matcher(s);
        return m.find() ? Double.parseDouble(m.group(1)) : 0;
    }

    private static String stringField(String s, String key) {
        Matcher m = Pattern.compile("\\\"" + Pattern.quote(key) + "\\\":\\\"((?:\\\\.|[^\\\"])*)\\\"").matcher(s);
        if (!m.find()) return "";
        return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private void js(String code) {
        if (web != null) web.evaluateJavascript(code, null);
    }

    private void stateChanged(int s) {
        if (s == 0) {
            if (curId != null) putPos(curId, 0);
            if (stopAfter) {
                stopAfter = false;
                shutdown();
                return;
            }
            int mode = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("endmode", 0);
            if (mode == 1) {
                js("player && (player.seekTo(0,true),player.playVideo())"); // إعادة
                return;
            }
            if (listHasMore()) return; // يوتيوب ينتقل تلقائيًا للفيديو التالي في قائمة التشغيل
            if (mode == 2 && playNext()) return; // التالي في القائمة
            shutdown();
            return;
        }
        if (s == 1) errStreak = 0;
        playing = (s == 1 || s == 3);
        playingNow = playing;
        if (s == 2) savePos();
        if (playing) applySpeed(false);
        if (playing) {
            if (!wake.isHeld()) wake.acquire();
            if (!wl.isHeld()) wl.acquire();
        } else {
            releaseLocks();
        }
    }

    private void fail(int code) {
        String msg;
        if (code == 101 || code == 150) {
            msg = "صاحب الفيديو لا يسمح بتشغيله خارج يوتيوب";
        } else if (code == 153) {
            msg = "يوتيوب رفض تهيئة المشغّل (153)";
        } else if (code == 100) {
            msg = "الفيديو غير موجود أو خاص";
        } else {
            msg = "خطأ في المشغّل (" + code + ")";
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        if (curList != null && errStreak++ < 5 && listHasMore()) {
            lastError = 0; // تخطَّ الفيديو المعطّل وتابع القائمة
            js("lastError=0;player&&player.nextVideo()");
            return;
        }
        if (getSharedPreferences(PREFS, MODE_PRIVATE).getInt("endmode", 0) == 2 && playNext()) return;
        shutdown();
    }

    private void releaseLocks() {
        if (wake != null && wake.isHeld()) wake.release();
        if (wl != null && wl.isHeld()) wl.release();
    }

    private void destroyWeb() {
        fbMode = false;
        fbGen++;
        poll.removeCallbacksAndMessages(null);
        hideMini();
        if (web != null) {
            try {
                web.stopLoading();
                web.loadUrl("about:blank");
                web.clearHistory();
                web.clearCache(true);
                web.destroy();
            } catch (Exception ignored) {
            }
            web = null;
        }
        playing = false;
        playingNow = false;
        pos = 0;
        dur = 0;
        lastError = 0;
        lastState = -2;
        listMode = false;
        plIndex = -1;
        plCount = 0;
    }

    private void shutdown() {
        if (remote != null) remote.setActive(false);
        savePos();
        ui.removeCallbacks(sleepRun);
        sleepAt = 0;
        stopAfter = false;
        destroyWeb();
        releaseLocks();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private long lastNotifyAt = 0;
    private String lastNotifySig = "";

    /** يحدّث الإشعار عند تغيّر الحالة، أو كل ثانيتين على الأكثر لتخفيف الحمل. */
    private void refresh() {
        if (web == null) return;
        String sig = playing + "|" + curId + "|" + title + "|" + plIndex + "|" + lastState;
        long now = android.os.SystemClock.elapsedRealtime();
        if (sig.equals(lastNotifySig) && now - lastNotifyAt < (getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("perf", false) ? 4000 : 2000)) return;
        lastNotifySig = sig;
        lastNotifyAt = now;
        updateRemote();
        announceSwitch();
        nm.notify(NOTIF_ID, build());
    }

    private PendingIntent pi(String action) {
        Intent i = new Intent(this, PlayerService.class).setAction(action);
        return PendingIntent.getService(this, action.hashCode(), i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @SuppressWarnings("deprecation")
    private Notification build() {
        boolean pl = playing;
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent oi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);

        String text;
        String sub = null;
        if (dur > 0) {
            text = (pl ? "" : "متوقف مؤقتًا — ") + ltr(fmt(pos) + " / " + fmt(dur));
            if (pl) {
                sub = "ينتهي " + ltr(new SimpleDateFormat("HH:mm", Locale.US)
                        .format(new Date(System.currentTimeMillis() + Math.max(0, dur - pos))));
            }
        } else {
            text = pl ? "يعمل الآن" : "متوقف مؤقتًا / جارٍ التحميل";
        }

        if (sleepAt > 0) {
            long left = sleepAt - SystemClock.elapsedRealtime();
            if (left > 0) {
                String z = "نوم بعد " + ltr(String.valueOf(left / 60000 + 1)) + " د";
                sub = sub == null ? z : sub + " • " + z;
            }
        }
        if (curList != null && plCount > 0 && plIndex >= 0) {
            String z = "فيديو " + ltr((plIndex + 1) + "/" + plCount);
            sub = sub == null ? z : z + " • " + sub;
        }
        if (stopAfter) {
            String z = "يتوقف بعد الفيديو";
            sub = sub == null ? z : sub + " • " + z;
        }
        int sk = skipSec();

        boolean vis = miniRoot != null && !miniParked;
        RemoteViews big = new RemoteViews(getPackageName(), R.layout.notif_big);
        RemoteViews small = new RemoteViews(getPackageName(), R.layout.notif_small);

        big.setTextViewText(R.id.n_title, title);
        big.setTextViewText(R.id.n_text, sub == null ? text : text + "  \u2022  " + sub);
        big.setImageViewResource(R.id.n_b_rew, R.drawable.ic_n_rew);
        big.setImageViewResource(R.id.n_b_play, pl ? R.drawable.ic_n_pause : R.drawable.ic_n_play);
        big.setImageViewResource(R.id.n_b_ff, R.drawable.ic_n_ff);
        big.setImageViewResource(R.id.n_b_video, vis ? R.drawable.ic_n_video_hide : R.drawable.ic_n_video_show);
        big.setImageViewResource(R.id.n_b_close, R.drawable.ic_n_close);
        big.setTextViewText(R.id.n_l_rew, ltr("\u2212" + sk) + " ث");
        big.setTextViewText(R.id.n_l_play, pl ? "إيقاف" : "تشغيل");
        big.setTextViewText(R.id.n_l_ff, ltr("+" + sk) + " ث");
        big.setTextViewText(R.id.n_l_video, vis ? "إخفاء" : "إظهار");
        big.setTextViewText(R.id.n_l_close, "إغلاق");
        int lv = curList != null ? View.VISIBLE : View.GONE;
        big.setViewVisibility(R.id.n_c_prev, lv);
        big.setViewVisibility(R.id.n_c_next, lv);
        big.setImageViewResource(R.id.n_b_prev, R.drawable.ic_n_prev);
        big.setImageViewResource(R.id.n_b_next, R.drawable.ic_n_next);
        big.setTextViewText(R.id.n_l_prev, "السابق");
        big.setTextViewText(R.id.n_l_next, "التالي");
        big.setOnClickPendingIntent(R.id.n_c_prev, pi(A_PREV));
        big.setOnClickPendingIntent(R.id.n_c_next, pi(A_NEXT));
        big.setOnClickPendingIntent(R.id.n_c_rew, pi(A_REW));
        big.setOnClickPendingIntent(R.id.n_c_play, pi(A_TOGGLE));
        big.setOnClickPendingIntent(R.id.n_c_ff, pi(A_FWD));
        big.setOnClickPendingIntent(R.id.n_c_video, pi(A_VIDEO));
        big.setOnClickPendingIntent(R.id.n_c_close, pi(A_STOP));
        // شريط مقسّم إلى 20 جزءًا: النقر على جزء ينقل الفيديو إليه (أندرويد لا يسمح بالسحب في هذا الإشعار)
        int dSec = dur / 1000, pSec = Math.max(0, Math.min(pos / 1000, dSec));
        if (dSec > 0) {
            int sg = segCount();
            android.content.SharedPreferences np = getSharedPreferences(PREFS, MODE_PRIVATE);
            boolean showBar = np.getBoolean("show_nbar", true);
            big.setViewVisibility(R.id.n_barwrap, showBar ? View.VISIBLE : View.GONE);
            int thDp = Math.max(2, Math.min(24, np.getInt("nbar_th", 8)));
            int padPx = dpx((24 - thDp) / 2f);
            big.setViewPadding(R.id.n_barwrap, 0, padPx, 0, padPx);
            big.setProgressBar(R.id.n_bar, 1000, (int) ((long) pSec * 1000L / dSec), false);
            for (int k = 0; k < 60; k++) {
                int vid = SEG_IDS[k];
                if (k >= sg) {
                    big.setViewVisibility(vid, View.GONE);
                    continue;
                }
                big.setViewVisibility(vid, View.VISIBLE);
                Intent si = new Intent(this, PlayerService.class).setAction(A_SEEKF).putExtra(EXTRA_VALUE, k);
                big.setOnClickPendingIntent(vid, PendingIntent.getService(this, 5000 + k, si,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            }
            big.setViewVisibility(R.id.n_time, View.VISIBLE);
            big.setTextViewText(R.id.n_time, fmt(pos) + " / " + fmt(dur));
        }

        if (!getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("min_btns", true)) {
            big.setViewVisibility(R.id.n_minrow, View.GONE);
        } else {
            big.setViewVisibility(R.id.n_minrow, View.VISIBLE);
            int ms = minStepSec();
            big.setTextViewText(R.id.n_m_back, ltr("\u2212") + stepLabel(ms));
            big.setTextViewText(R.id.n_m_fwd, ltr("+") + stepLabel(ms));
            big.setOnClickPendingIntent(R.id.n_m_back, pi(A_MINB));
            big.setOnClickPendingIntent(R.id.n_m_fwd, pi(A_MINF));
        }

        small.setTextViewText(R.id.s_title, title);
        small.setTextViewText(R.id.s_text, text);
        small.setImageViewResource(R.id.s_rew, R.drawable.ic_n_rew);
        small.setImageViewResource(R.id.s_play, pl ? R.drawable.ic_n_pause : R.drawable.ic_n_play);
        small.setImageViewResource(R.id.s_ff, R.drawable.ic_n_ff);
        small.setOnClickPendingIntent(R.id.s_rew, pi(A_REW));
        small.setOnClickPendingIntent(R.id.s_play, pi(A_TOGGLE));
        small.setOnClickPendingIntent(R.id.s_ff, pi(A_FWD));

        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
        return nb
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFFE5384D)
                .setContentTitle(title)
                .setContentText(text)
                .setSubText(sub)
                .setContentIntent(oi)
                .setOngoing(pl)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setCustomContentView(small)
                .setCustomBigContentView(big)
                .build();
    }

    @Override
    public void onDestroy() {
        active = false;
        sleepAt = 0;
        stopAfter = false;
        ui.removeCallbacksAndMessages(null);
        if (remote != null) {
            remote.release();
            remote = null;
        }
        destroyWeb();
        releaseLocks();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
