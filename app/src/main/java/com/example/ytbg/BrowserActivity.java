package com.example.ytbg;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * واجهة تصفح يوتيوب (m.youtube.com) داخل التطبيق: بحث عن فيديو/قناة/قائمة تشغيل كما في يوتيوب،
 * مع شريط علوي (الرئيسية، تحديث، الإعدادات) وزر «تشغيل في الخلفية» أسفل الشاشة.
 * لا يوجد أي جسر Java↔JavaScript؛ نقرأ من الصفحة فقط عبر evaluateJavascript.
 */
public class BrowserActivity extends Activity {

    private static final String HOME = "https://m.youtube.com/?hl=ar";

    private final Handler h = new Handler(Looper.getMainLooper());
    private FrameLayout holder;
    private WebView web;
    private ProgressBar progress;
    private LinearLayout strip;
    private TextView stripTitle, stripToggle;
    private LinearLayout seekRow;           // شريط سحب موضع الفيديو (أثناء التشغيل في الخلفية)
    private android.widget.SeekBar seekBar;
    private TextView seekCur, seekTot;
    private boolean seekDrag = false;
    private boolean dark;
    private Bundle savedWebState;
    private boolean lastHide;
    // ملء الشاشة للفيديو
    private View fsView;
    private VolumeLayout fsBox;
    private WebChromeClient.CustomViewCallback fsCb;
    private boolean lastPerf;
    private boolean lastMobile;
    private static String defUa = null;   // وكيل المستخدم الافتراضي للـ WebView
    private static final Pattern CH = Pattern.compile("/channel/(UC[A-Za-z0-9_-]{22})");
    private static final String HIDE_JS =
            "(function(){var id='__nosh';var s=document.getElementById(id);if(!s){s=document.createElement('style');s.id=id;(document.head||document.documentElement).appendChild(s);}s.textContent='ytm-reel-shelf-renderer,ytm-shorts-lockup-view-model,ytm-shorts-lockup-view-model-v2,.pivot-shorts{display:none!important}';})();window.__noshOff=0;(function(){ if(window.__noshInit){if(window.__noshScan)window.__noshScan();return;} window.__noshInit=1; var ITEM='ytm-video-with-context-renderer,ytm-compact-video-renderer,ytm-reel-item-renderer,ytm-shorts-lockup-view-model,ytm-shorts-lockup-view-model-v2,yt-lockup-view-model,ytm-lockup-view-model,ytm-grid-video-renderer,ytm-playlist-video-renderer,ytm-media-item'; function hide(e){if(e){e.setAttribute('data-nosh','1');e.style.setProperty('display','none','important');}} function topEl(a){var e=a.closest(ITEM);if(!e)return null;var r=e.closest('ytm-rich-item-renderer');return r||e;} function scan(){  if(window.__noshOff)return;  var i,t,as=document.querySelectorAll('a[href*=\"/shorts/\"]');  for(i=0;i<as.length;i++){t=topEl(as[i]);if(t)hide(t);}  var ov=document.querySelectorAll('[overlay-style=\"SHORTS\"],[data-style=\"SHORTS\"]');  for(i=0;i<ov.length;i++){t=topEl(ov[i]);if(t)hide(t);}  var sec=document.querySelectorAll('ytm-rich-section-renderer');  for(i=0;i<sec.length;i++){var s=sec[i];if(s.querySelector('a[href*=\"/shorts/\"]')&&!s.querySelector('a[href*=\"/watch\"]'))hide(s);}  var ps=document.querySelectorAll('.pivot-shorts,ytm-reel-shelf-renderer');for(i=0;i<ps.length;i++){t=ps[i].closest('ytm-pivot-bar-item-renderer,ytm-item-section-renderer');if(t)hide(t);}  var tabs=document.querySelectorAll('a[href$=\"/shorts\"]');  for(i=0;i<tabs.length;i++){hide(tabs[i].closest('yt-tab-shape')||tabs[i]);}  var chips=document.querySelectorAll('ytm-chip-cloud-chip-renderer,chip-shape,yt-chip-cloud-chip-renderer');  for(i=0;i<chips.length;i++){if(/shorts/i.test(chips[i].textContent||''))hide(chips[i]);} } window.__noshScan=scan; var tm=null; new MutationObserver(function(){if(tm)return;tm=setTimeout(function(){tm=null;if(document.hidden)return;scan();},/^\\/watch/.test(location.pathname)?3000:800);}).observe(document.documentElement,{childList:true,subtree:true}); scan();})();";
    /** وضع الأداء: تنسيق CSS فقط بدون مراقب DOM ولا فحص دوري. */
    private static final String HIDE_LITE = HIDE_JS.substring(0, HIDE_JS.indexOf("window.__noshOff=0;"));
    private static final String SHOW_JS =
            "window.__noshOff=1;var st=document.getElementById('__nosh');if(st)st.remove();var hs=document.querySelectorAll('[data-nosh]');for(var k=0;k<hs.length;k++){hs[k].style.removeProperty('display');hs[k].removeAttribute('data-nosh');}";
    /** يصلح قص عناوين الفيديوهات المقترحة (سطر العنوان المقصوص) ويحسّن شكل البطاقات. CSS فقط. */
    private static final String FIX_JS =
            "(function(){var id='__ytbgfix';var s=document.getElementById(id);if(!s){s=document.createElement('style');s.id=id;(document.head||document.documentElement).appendChild(s);}"
            + "s.textContent='"
            + "[class*=media-item-headline],[class*=lockup-metadata-view-model-wiz__title],[class*=lockup-metadata-view-model__title],[class*=lockup-metadata-view-model-wiz__heading],ytm-compact-video-renderer h4,ytm-video-with-context-renderer h3,ytm-video-with-context-renderer h4{"
            + "max-height:none!important;height:auto!important;overflow:hidden!important;-webkit-line-clamp:3!important;line-height:1.5!important;white-space:normal!important;text-overflow:ellipsis!important;font-weight:600!important}"
            + "[class*=media-item-metadata],[class*=lockup-metadata-view-model-wiz__metadata],[class*=lockup-metadata-view-model__metadata]{max-height:none!important;height:auto!important;overflow:visible!important;line-height:1.45!important}"
            + "ytm-compact-video-renderer,ytm-video-with-context-renderer,yt-lockup-view-model{margin-bottom:10px!important}"
            + "ytm-compact-video-renderer [class*=thumbnail],yt-lockup-view-model [class*=image]{border-radius:12px!important;overflow:hidden!important}';})();";

    /** ملء شاشة التابلت في وضع التوسيع: تكبير موحّد (نفس النسبة، بدون تمديد) مع قص الزائد. */
    private static final String FILL_JS =
            "(function(){var v=document.querySelector('video');if(!v)return;"
            + "v.style.transform='';v.style.transformOrigin='';var r=v.getBoundingClientRect();"
            + "var W=window.innerWidth,H=window.innerHeight;if(r.width<50||r.height<50)return;"
            + "var k=Math.max(W/r.width,H/r.height);if(k>1.003&&k<2){v.style.transformOrigin='center center';v.style.transform='scale('+k+')';}})();";
    private static final String UNFILL_JS =
            "(function(){var v=document.querySelector('video');if(v){v.style.transform='';v.style.transformOrigin='';}})();";

    private static final String PAUSE_JS =
            "(function(){var v=document.querySelector('video');if(v){window.__ytbgWas=!v.paused;v.pause();}})();";
    private static final String RESUME_JS =
            "(function(){var v=document.querySelector('video');if(v&&window.__ytbgWas){v.play();}window.__ytbgWas=false;})();";
    private static final String SUGG_JS =
            "(function(){var m={},k=[],a=document.querySelectorAll('a[href*=watch]');"
            + "for(var i=0;i<a.length;i++){var x=(a[i].getAttribute('href')||'').match(/[?&]v=([A-Za-z0-9_-]{11})/);if(!x)continue;"
            + "var t=(a[i].getAttribute('aria-label')||a[i].getAttribute('title')||a[i].textContent||'').replace(/\\s+/g,' ').trim();"
            + "if(!(x[1] in m)){m[x[1]]=t;k.push(x[1]);}else if(t.length>m[x[1]].length)m[x[1]]=t;}"
            + "var o=[];for(var j=0;j<k.length&&j<300;j++)o.push(k[j]+'\\u0001'+m[k[j]]);return o.join('\\u0002');})()";
    /** موضع نقطة آمنة داخل الفيديو (ليست أزرار التحكم) لإرسال لمسة حقيقية تمنح صلاحية ملء الشاشة. */
    private static final String RECT_JS =
            "(function(){var v=document.querySelector('video');if(!v||v.readyState<1)return '';var r=v.getBoundingClientRect();"
            + "if(r.width<100||r.height<80)return '';return Math.round(r.left+r.width*0.25)+','+Math.round(r.top+r.height*0.6)+','+window.devicePixelRatio;})()";
    private static final String FS_JS =
            "(function(){var v=document.querySelector('video');if(!v)return;"
            + "var c=v.closest('.html5-video-player')||v.closest('#player')||v.parentElement;"
            + "var f=c.requestFullscreen||c.webkitRequestFullscreen;if(f)f.call(c);})();";

    private final java.util.ArrayList<String[]> cands = new java.util.ArrayList<>(); // {id, title}
    private int cIdx = 0;
    private FrameLayout browseView;
    private ImageView bImg;
    private TextView bTitle, bInfo;
    private String pendingFsId = null;
    private int fsTries = 0;
    private static final android.util.LruCache<String, android.graphics.Bitmap> BTH =
            new android.util.LruCache<>(12);

    private int swipeSrc() {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getInt("swipe_src", 1);
    }

    /** سحب يمين/يسار فوق الفيديو في ملء الشاشة: يوقف الفيديو ويعرض بطاقات فيديوهات متسلسلة دون مغادرة ملء الشاشة. */
    private void swipeNav(final boolean next) {
        if (web == null || swipeSrc() == 0 || fsView == null) return;
        if (browseView != null) {
            browseMove(next ? 1 : -1);
            return;
        }
        final String cur = PlayerService.parseVideoId(web.getUrl());
        browseCur = cur;
        moreTok = null;
        expanded.clear();
        if (cur != null) expanded.add(cur);
        web.evaluateJavascript(PAUSE_JS, null);
        cands.clear();
        // قائمة موحّدة بكل ما عُرض من أي مصدر (دائمة) + خوارزمية تتبدل مع كل تبديل مصدر أو تشغيل بطاقة
        loadSeen();
        final int algo = sp().getInt("algo_n", 0);
        sp().edit().putInt("algo_n", algo + 1).apply();
        algoMode = algo % 3;
        if (swipeSrc() == 1) {
            for (String e : getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getString("history", "").split("\n")) {
                String[] x = e.split("\t", 3);
                if (x.length == 3 && PlayerService.parseVideoId("https://youtu.be/" + x[0]) != null
                        && !x[0].equals(cur) && (histRepeat() || !seenSub.contains(x[0]))) cands.add(new String[]{x[0], x[2]});
            }
            reorderCands();
            startBrowse();
        } else if (swipeSrc() == 3) {
            startSubs(cur);
        } else {
            web.evaluateJavascript(SUGG_JS, val -> {
                mergeSugg(val, cur);
                reorderCands();
                startBrowse();
                if (cands.size() < 30) loadMore(cur, null);
            });
        }
    }

    // ---------- التحكم الصوتي (دون إنترنت، Vosk) أثناء ملء الشاشة ----------
    private VoiceControl voice;
    private boolean voiceAsked = false;

    private boolean voiceOn() {
        return sp().getBoolean("voice_ctl", false);
    }

    private void ensureVoice() {
        updateTopMic();
        if (searching) return;   // الميكروفون مشغول بالبحث الصوتي
        boolean launch = micFromLaunch();
        boolean want = voiceOn() && (fsView != null || launch);
        if (want && launch) {
            if (micSessionOff) want = false;                                          // أُغلق بالصوت أو بالزر في هذه الجلسة
            else if (fsView == null && bp("mic_headset", false) && !headsetOn()) want = false;   // سماعة فقط
        }
        if (!want) {
            if (voice != null) voice.stop();
            return;
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (!voiceAsked) {
                voiceAsked = true;
                requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 77);
            }
            return;
        }
        if (voice == null) voice = new VoiceControl(this, cmd -> h.post(() -> onVoice(cmd)), msg -> toast(msg));
        voice.setGate(() -> bp("wake_on", false) && micFromLaunch() && fsView == null && browseView == null && !vsActive);
        voice.start();
    }

    /**
     * نظام الأوامر الصوتية:
     * - الوضع العادي (البطاقات مغلقة، الفيديو يعمل): لا يُعتدّ بأي كلام إلا عبارة «تشغيل البطاقة/البطاقات»،
     *   فصوت الفيديو لا يؤثر.
     * - وضع البطاقات (الفيديو متوقف): تعمل أوامر التالي/رجوع/تشغيل/إلغاء، و«اغلاق البطاقة/البطاقات» يغلقها ويعود للوضع العادي.
     * - تشغيل فيديو من بطاقة يعيد التطبيق للوضع العادي تلقائيًا.
     */
    private void onVoice(int cmd) {
        if (cmd == VoiceControl.SEARCH) {   // «بحث»: يعمل في أي وضع
            startVoiceSearch();
            return;
        }
        if (cmd == VoiceControl.AGAIN) { repeatVoiceSearch(); return; }
        if (cmd == VoiceControl.SUBSCRIBE || cmd == VoiceControl.LIKE || cmd == VoiceControl.LATER) { voiceExtra(cmd); return; }
        if (cmd >= VoiceControl.NUM_BASE && cmd < 200) {   // «رقم N»: يعمل فقط أثناء نتائج البحث الصوتي
            if (vsActive) vsPick(cmd - VoiceControl.NUM_BASE);
            return;
        }
        if (cmd >= 200) return;
        if (vsActive && browseView == null) {   // التحكم في نتائج البحث الصوتي
            if (cmd == VoiceControl.NEXT) { vsScroll(1); return; }
            if (cmd == VoiceControl.BACK) { vsScroll(-1); return; }
            if (cmd == VoiceControl.CANCEL || cmd == VoiceControl.CLOSE) { vsStop(); say("تم إغلاق نتائج البحث"); return; }
        }
        if (cmd == VoiceControl.MIC_OFF) {   // «اغلاق الميكروفون»: يطفئ سويتش التحكم الصوتي ويوقف الاستماع (يُعاد فتحه بزر الميكروفون في ملء الشاشة أو من الإعدادات)
            if (micFromLaunch() && fsView == null && !bp("mic_off_persist", false)) {
                micSessionOff = true;   // إغلاق لهذه الجلسة فقط؛ يُعاد بزر الميكروفون في الأعلى
                if (voice != null) voice.stop();
                updateTopMic();
                say("\uD83D\uDD07 تم إغلاق الميكروفون — اضغط زر \uD83C\uDF99 في الأعلى لإعادته");
            } else {
                setMic(false);
            }
            return;
        }
        if (cmd == VoiceControl.STOP) {   // «ايقاف الفيديو»: إيقاف مؤقت فوري (يعمل في الوضعين)
            if (web != null) web.evaluateJavascript("(function(){var v=document.querySelector('video');if(v)v.pause();})()", null);
            toast("\u23F8 تم إيقاف الفيديو");
            return;
        }
        if (cmd == VoiceControl.RESUME) {   // «تشغيل الفيديو»: يستأنف الفيديو؛ وإن كانت البطاقات مفتوحة يشغّل البطاقة المعروضة
            if (browseView != null) {
                playCandidate();
            } else if (web != null) {
                web.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){var r=v.play();if(r&&r.catch)r.catch(function(){});}})()", null);
                toast("\u25B6 تم تشغيل الفيديو");
            }
            return;
        }
        if (cmd == VoiceControl.MUTE || cmd == VoiceControl.UNMUTE) {
            voiceMute(cmd == VoiceControl.MUTE);
            return;
        }
        if (cmd == VoiceControl.VOL_UP || cmd == VoiceControl.VOL_DOWN) {   // يعمل في الوضعين
            voiceVolume(cmd == VoiceControl.VOL_UP ? 1 : -1);
            return;
        }
        if (browseView == null) {
            if (cmd == VoiceControl.OPEN && fsView != null) swipeNav(true);
            return;   // أي أمر آخر يُتجاهل تمامًا والبطاقات مغلقة
        }
        if (cmd == VoiceControl.NEXT) browseMove(1);
        else if (cmd == VoiceControl.BACK) browseMove(-1);
        else if (cmd == VoiceControl.PLAY || cmd == VoiceControl.OPEN) playCandidate();
        else if (cmd == VoiceControl.CANCEL || cmd == VoiceControl.CLOSE) closeBrowse(true);
    }


    // ---------- الميكروفون: وضع التشغيل + البحث الصوتي ----------
    /** وضع الميكروفون: false = في ملء الشاشة فقط (الافتراضي)، true = منذ فتح التطبيق. */
    private boolean micFromLaunch() {
        return sp().getInt("mic_mode", 0) == 1;
    }

    private boolean searching = false;
    private android.speech.SpeechRecognizer sr;
    private boolean vsActive = false;
    private int vsType = 0;           // 0 فيديوهات، 1 قنوات، 2 قوائم تشغيل (ما يُرقَّم الآن في الصفحة)
    private long vsUntil = 0;

    private static final String VS_JS =
            "(function(t,nat){var w=window;\n"
            + "if(!w.__vsInit){w.__vsInit=1;var st=document.createElement('style');\n"
            + "st.textContent='.__vsb{position:absolute;z-index:2147483000;background:#d81b60;color:#fff;font:bold 18px sans-serif;min-width:30px;height:30px;line-height:30px;text-align:center;border-radius:15px;padding:0 6px;box-shadow:0 1px 4px #000a;pointer-events:none}';\n"
            + "(document.head||document.documentElement).appendChild(st);}\n"
            + "function key(a){var u;try{u=new URL(a.href,location.href);}catch(e){return null;}var m;\n"
            + " if(t==0){if(u.pathname!=='/watch')return null;m=u.searchParams.get('v');return m?'v'+m:null;}\n"
            + " if(t==1){m=u.pathname.match(/^\\/(@[^\\/]+|channel\\/[^\\/]+|c\\/[^\\/]+|user\\/[^\\/]+)/);return m?'c'+m[1]:null;}\n"
            + " m=u.searchParams.get('list');return(m&&(u.pathname==='/playlist'||u.pathname==='/watch'))?'p'+m:null;}\n"
            + "var olds=document.querySelectorAll('.__vsb');for(var i=0;i<olds.length;i++)olds[i].remove();\n"
            + "var seen={},items=[],as=document.querySelectorAll('a[href]');\n"
            + "for(var i=0;i<as.length&&items.length<99;i++){var a=as[i],k=key(a);if(!k||seen[k])continue;\n"
            + " var r=a.getBoundingClientRect();if(r.width<40||r.height<20)continue;\n"
            + " var cs=getComputedStyle(a);if(cs.visibility==='hidden'||cs.display==='none')continue;\n"
            + " seen[k]=1;\n"
            + " var c=a;for(var j=0;j<8&&c.parentElement;j++){c=c.parentElement;var tn=c.tagName.toLowerCase();if(/renderer|lockup|media-item/.test(tn))break;}\n"
            + " var hh=c.querySelector('h3,h4,[class*=headline],[class*=title]');\n"
            + " var ti=((hh&&hh.innerText)||a.getAttribute('aria-label')||a.innerText||'').trim().split('\\n')[0];\n"
            + " var im=c.querySelector('img');\n"
            + " items.push({a:a,k:k,t:ti,i:im?(im.currentSrc||im.src||''):''});\n"
            + " if(!nat){var b=document.createElement('div');b.className='__vsb';b.textContent=items.length;\n"
            + "  b.style.top=(r.top+(w.pageYOffset||0)+4)+'px';b.style.left=(r.left+(w.pageXOffset||0)+4)+'px';\n"
            + "  document.body.appendChild(b);}}\n"
            + "w.__vsItems=items;\n"
            + "w.__vsOpen=function(n){var it=w.__vsItems&&w.__vsItems[n-1];return it?(it.k+'|'+it.a.href):'';};\n"
            + "return nat?JSON.stringify(items.map(function(x){return{k:x.k,h:x.a.href,t:x.t,i:x.i};})):'';\n"
            + "})(%T%,%N%)";

    private final Runnable vsLoop = new Runnable() {
        @Override
        public void run() {
            if (!vsActive || web == null) return;
            String u = web.getUrl();
            if (System.currentTimeMillis() > vsUntil || (u != null && u.contains("/watch"))) {
                vsStop();
                return;
            }
            final boolean nat = vsNativeOn;
            web.evaluateJavascript(VS_JS.replace("%T%", String.valueOf(vsType)).replace("%N%", String.valueOf(nat)), val -> {
                if (!nat || !vsActive || val == null || val.length() < 5) return;
                try {
                    Object o = new org.json.JSONTokener(val).nextValue();
                    if (o instanceof String) vsRender(new org.json.JSONArray((String) o));
                } catch (Throwable ignored) {
                }
            });
            h.postDelayed(this, 1500);
        }
    };

    private void vsStop() {
        vsActive = false;
        vsNativeOn = false;
        h.removeCallbacks(vsLoop);
        if (holder != null) {
            if (vsNative != null) holder.removeView(vsNative);
            if (vsFooter != null) holder.removeView(vsFooter);
        }
        vsNative = null;
        vsRows = null;
        vsFooter = null;
        vsSig = "";
        if (web != null) web.evaluateJavascript("(function(){var o=document.querySelectorAll('.__vsb');for(var i=0;i<o.length;i++)o[i].remove();window.__vsItems=null;})()", null);
    }

    private void vsBegin(final int type) {
        vsType = type;
        vsActive = true;
        vsUntil = System.currentTimeMillis() + 180000;
        h.removeCallbacks(vsLoop);
        if (holder != null) {
            if (vsNative != null) holder.removeView(vsNative);
            if (vsFooter != null) holder.removeView(vsFooter);
        }
        vsNative = null;
        vsRows = null;
        vsFooter = null;
        vsSig = "";
        vsNativeOn = bp("vs_native", false);
        if (vsNativeOn && holder != null) {
            vsNative = new android.widget.ScrollView(this);
            vsNative.setBackgroundColor(0xF2101010);
            vsRows = new LinearLayout(this);
            vsRows.setOrientation(LinearLayout.VERTICAL);
            vsRows.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            vsRows.setPadding(0, dp(6), 0, dp(54));
            TextView wait = new TextView(this);
            wait.setText("جارٍ تحميل النتائج…");
            wait.setTextColor(0xFFCCCCCC);
            wait.setTextSize(15);
            wait.setPadding(dp(16), dp(16), dp(16), dp(16));
            vsRows.addView(wait);
            vsNative.addView(vsRows, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            holder.addView(vsNative, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (bp("vs_footer", true) && holder != null) {
            vsFooter = new TextView(this);
            vsFooter.setText("\uD83C\uDF99 «رقم واحد» … «رقم عشرة» \u2022 «التالي» \u2193 \u2022 «رجوع» \u2191 \u2022 «بحث» \u2022 «إلغاء» \u2715"
                    + "   [" + (type == 1 ? "قنوات" : type == 2 ? "قوائم تشغيل" : "فيديوهات") + "]");
            vsFooter.setTextColor(0xFFFFFFFF);
            vsFooter.setTextSize(13);
            vsFooter.setGravity(Gravity.CENTER);
            vsFooter.setBackgroundColor(0xE6000000);
            vsFooter.setPadding(dp(8), dp(8), dp(8), dp(8));
            holder.addView(vsFooter, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        }
        h.postDelayed(vsLoop, 1500);
    }

    private void vsScroll(int dir) {
        if (vsNative != null) {
            vsNative.smoothScrollBy(0, dir * Math.round(vsNative.getHeight() * 0.8f));
            return;
        }
        if (web != null) web.evaluateJavascript("window.scrollBy(0," + dir + "*Math.round(innerHeight*0.8))", null);
    }

    /** يفتح النتيجة رقم n حسب نوعها: فيديو يُشغَّل، قناة تُعرض فيديوهاتها مرقّمة، قائمة تشغيل تبدأ من أول فيديو. */
    private void vsPick(final int n) {
        if (web == null) return;
        vsUntil = System.currentTimeMillis() + 180000;
        if (vsNativeOn && !vsItems.isEmpty()) {
            if (n >= 1 && n <= vsItems.size()) vsOpenItem(n, vsItems.get(n - 1)[0], vsItems.get(n - 1)[1]);
            else say("لا توجد نتيجة بالرقم " + n);
            return;
        }
        web.evaluateJavascript("(function(){return window.__vsOpen?window.__vsOpen(" + n + "):'';})()", val -> {
            String s = unjson(val);
            int bar = s == null ? -1 : s.indexOf('|');
            if (bar < 2) {
                say("لا توجد نتيجة بالرقم " + n);
                return;
            }
            vsOpenItem(n, s.substring(0, bar), s.substring(bar + 1));
        });
    }

    private void vsOpenItem(final int n, String k, String href) {
        if (web == null || k == null || k.isEmpty()) return;
        {
            char c = k.charAt(0);
            if (c == 'v') {
                vsStop();
                web.evaluateJavascript("location.replace('https://m.youtube.com/watch?v=" + k.substring(1).replaceAll("[^A-Za-z0-9_-]", "") + "')", null);
                say("\u25B6 تشغيل النتيجة " + n);
            } else if (c == 'c') {
                String u = href.split("[?#]")[0];
                if (!u.endsWith("/videos")) u += "/videos";
                vsBegin(0);
                web.loadUrl(u);
                say("\uD83D\uDCFA فيديوهات القناة: قل «رقم ...» لتشغيل فيديو");
            } else if (c == 'p') {
                vsStop();
                web.loadUrl("https://m.youtube.com/playlist?list=" + k.substring(1).replaceAll("[^A-Za-z0-9_-]", ""));
                say("\u25B6 تشغيل قائمة التشغيل " + n);
                playFirstOfPlaylist(6);
            }
        }
    }

    private void playFirstOfPlaylist(final int tries) {
        if (tries <= 0) return;
        h.postDelayed(() -> {
            if (web == null) return;
            String u = web.getUrl();
            if (u != null && u.contains("/watch")) return;   // بدأ التشغيل
            web.evaluateJavascript("(function(){var a=document.querySelector('a[href*=\"/watch?v=\"]');if(a){a.click();return 1;}return 0;})()",
                    val -> { if (!"1".equals(val)) playFirstOfPlaylist(tries - 1); });
        }, 1800);
    }

    /** يوقف Vosk ويستمع عبر خدمة جوجل للكلام الحر، ثم يبحث في يوتيوب حسب النوع المختار أو المنطوق. */
    private void startVoiceSearch() {
        if (searching) return;
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
            say("البحث الصوتي يحتاج خدمة التعرف على الكلام من جوجل (غير متوفرة)");
            return;
        }
        searching = true;
        if (voice != null) voice.stop();   // يحرر الميكروفون
        say("\uD83C\uDF99 قل ما تريد البحث عنه… (قل «قناة» أو «قائمة» أولًا لتغيير النوع)");
        h.postDelayed(() -> {
            if (!searching) return;
            try {
                sr = android.speech.SpeechRecognizer.createSpeechRecognizer(this);
                sr.setRecognitionListener(new android.speech.RecognitionListener() {
                    public void onReadyForSpeech(Bundle p) { }
                    public void onBeginningOfSpeech() { }
                    public void onRmsChanged(float r) { }
                    public void onBufferReceived(byte[] b) { }
                    public void onEndOfSpeech() { }
                    public void onPartialResults(Bundle p) { }
                    public void onEvent(int t, Bundle p) { }
                    public void onError(int e) {
                        finishVoiceSearch(null);
                        say(e == android.speech.SpeechRecognizer.ERROR_NO_MATCH || e == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                                ? "لم أسمع شيئًا، قل «بحث» وحاول مرة أخرى" : "تعذر البحث الصوتي (رمز " + e + ")، تأكد من الإنترنت");
                    }
                    public void onResults(Bundle r) {
                        java.util.ArrayList<String> l = r.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
                        finishVoiceSearch(l == null || l.isEmpty() ? null : l.get(0));
                    }
                });
                android.content.Intent i = new android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH);
                i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "ar");
                i.putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 1);
                sr.startListening(i);
            } catch (Throwable t) {
                finishVoiceSearch(null);
                say("تعذر بدء البحث الصوتي");
            }
        }, 700);
        h.postDelayed(() -> { if (searching && sr != null) { finishVoiceSearch(null); say("انتهت مهلة البحث الصوتي"); } }, 15000);
    }

    private void cancelVoiceSearch() {
        searching = false;
        if (sr != null) {
            try { sr.cancel(); sr.destroy(); } catch (Throwable ignored) { }
            sr = null;
        }
    }

    private void finishVoiceSearch(String text) {
        cancelVoiceSearch();
        ensureVoice();   // يعيد استماع الأوامر
        if (text == null || text.trim().isEmpty() || web == null) return;
        String q = text.trim();
        int type = Math.max(0, Math.min(2, sp().getInt("vs_type", 0)));
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "^(?:ابحث\\s+عن\\s+|بحث\\s+عن\\s+)?(?:(قنا[ةه]|قنوات)|(قائم[ةه]\\s+تشغيل|قوائم\\s+تشغيل|قائم[ةه]|قوائم)|(فيديوهات|فيديو|مقاطع|مقطع))\\s+").matcher(q);
        if (m.find()) {
            type = m.group(1) != null ? 1 : m.group(2) != null ? 2 : 0;
            q = q.substring(m.end()).trim();
        } else {
            q = q.replaceFirst("^(ابحث\\s+عن|بحث\\s+عن)\\s+", "");
        }
        if (q.isEmpty()) return;
        runSearch(type, q);
    }


    // ---------- زر الميكروفون العلوي + مؤشر الاستماع + سماعة ----------
    private TextView micTop;
    private boolean micSessionOff = false;
    private boolean blink = false;

    private boolean bp(String k, boolean def) {
        return sp().getBoolean(k, def);
    }

    private void updateTopMic() {
        if (micTop == null) return;
        boolean launch = micFromLaunch();
        micTop.setVisibility(launch ? View.VISIBLE : View.GONE);
        if (!launch) return;
        boolean listening = voice != null && voice.isListening() && !micSessionOff && voiceOn();
        micTop.setText(listening || searching ? "\uD83C\uDF99" : "\uD83D\uDD07");
        if (bp("mic_ind", true) && (listening || searching)) {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(searching ? 0xCCFF8F00 : 0xCCD32F2F);   // أحمر = يستمع الآن، برتقالي = بحث صوتي
            micTop.setBackground(g);
            blink = !blink;
            micTop.setAlpha(blink ? 1f : 0.7f);
        } else {
            micTop.setBackground(null);
            micTop.setAlpha(listening ? 1f : 0.5f);
        }
    }

    private void toggleTopMic() {
        if (voiceOn() && !micSessionOff) {
            micSessionOff = true;
            if (voice != null) voice.stop();
            toast("تم إغلاق الميكروفون");
        } else {
            micSessionOff = false;
            if (!voiceOn()) sp().edit().putBoolean("voice_ctl", true).apply();
            voiceAsked = false;
            toast("تم فتح الميكروفون");
            ensureVoice();
        }
        updateTopMic();
    }

    private boolean headsetOn() {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            for (android.media.AudioDeviceInfo d : am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET || t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == android.media.AudioDeviceInfo.TYPE_USB_HEADSET || t == 26 /* BLE headset */) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    // ---------- أوامر الفيديو: اشترك / أعجبني / للمشاهدة لاحقًا ----------
    private void voiceExtra(int cmd) {
        if (!bp("cmd_extra", true) || web == null || browseView != null) return;
        String u = web.getUrl();
        if (u == null || !u.contains("/watch")) {
            say("افتح فيديو أولًا");
            return;
        }
        if (cmd == VoiceControl.LIKE) {
            clickLike(false);
        } else if (cmd == VoiceControl.SUBSCRIBE) {
            int mode = sp().getInt("sub_mode", 0);   // 0 محلي، 1 يوتيوب، 2 الاثنان
            if (mode == 0 || mode == 2) subscribeHere();
            if (mode == 1 || mode == 2) {
                web.evaluateJavascript("(function(){var bs=document.querySelectorAll('button,[role=button]');for(var i=0;i<bs.length;i++){var a=(bs[i].getAttribute('aria-label')||bs[i].innerText||'').trim();"
                        + "if(/^(subscribe|اشترك)/i.test(a)&&!/unsubscribe|إلغاء الاشتراك|subscribed|تم الاشتراك/i.test(a)){bs[i].click();return 'ok';}}return '';})()",
                        val -> say(val != null && val.contains("ok") ? "\uD83D\uDD14 تم الاشتراك في يوتيوب" : "تعذّر زر الاشتراك (هل سجّلت الدخول؟)"));
            }
        } else if (cmd == VoiceControl.LATER) {
            web.evaluateJavascript("(function(){var bs=document.querySelectorAll('button,[role=button]');for(var i=0;i<bs.length;i++){var a=(bs[i].getAttribute('aria-label')||bs[i].innerText||'').trim();"
                    + "if(/^(save|حفظ)/i.test(a)){bs[i].click();return 'ok';}}return '';})()", val -> {
                if (val == null || !val.contains("ok")) {
                    say("تعذّر زر الحفظ");
                    return;
                }
                h.postDelayed(() -> web.evaluateJavascript("(function(){var es=document.querySelectorAll('li,button,[role=checkbox],[role=button],ytm-playlist-add-to-option-renderer,div');"
                        + "for(var i=0;i<es.length;i++){var t=(es[i].innerText||'').trim();if(t.length<40&&/^(watch later|المشاهدة لاحق)/i.test(t)){es[i].click();return 'ok';}}return '';})()",
                        v2 -> say(v2 != null && v2.contains("ok") ? "\uD83D\uDD16 أُضيف للمشاهدة لاحقًا" : "تعذّر العثور على «المشاهدة لاحقًا»")), 1000);
            });
        }
    }

    // ---------- سجل البحث الصوتي ----------
    private void vsHistAdd(int type, String q) {
        if (!bp("vs_hist_on", true)) return;
        String old = sp().getString("vs_hist", "");
        StringBuilder sb = new StringBuilder(type + "\t" + q.replace('\n', ' '));
        int n = 1;
        for (String line : old.split("\n")) {
            if (line.isEmpty() || line.endsWith("\t" + q) || n >= 20) continue;
            sb.append('\n').append(line);
            n++;
        }
        sp().edit().putString("vs_hist", sb.toString()).apply();
    }

    private void repeatVoiceSearch() {
        String old = sp().getString("vs_hist", "");
        int e = old.indexOf('\n');
        String first = e < 0 ? old : old.substring(0, e);
        int tab = first.indexOf('\t');
        if (tab < 1) {
            say("لا يوجد بحث سابق");
            return;
        }
        try {
            runSearch(Integer.parseInt(first.substring(0, tab)), first.substring(tab + 1));
        } catch (NumberFormatException ex) {
            say("لا يوجد بحث سابق");
        }
    }

    private void runSearch(int type, String q) {
        if (web == null || q == null || q.trim().isEmpty()) return;
        vsHistAdd(type, q);
        String spv = type == 0 ? "EgIQAQ%253D%253D" : type == 1 ? "EgIQAg%253D%253D" : "EgIQAw%253D%253D";
        String url;
        try {
            url = "https://m.youtube.com/results?search_query=" + java.net.URLEncoder.encode(q, "UTF-8") + "&sp=" + spv;
        } catch (Exception e) {
            return;
        }
        vsBegin(type);
        web.loadUrl(url);
        say("\uD83D\uDD0D " + q);
    }

    // ---------- طبقة نتائج البحث الأصلية (اختيارية) ----------
    private android.widget.ScrollView vsNative;
    private LinearLayout vsRows;
    private TextView vsFooter;
    private boolean vsNativeOn = false;
    private String vsSig = "";
    private java.util.ArrayList<String[]> vsItems = new java.util.ArrayList<>();   // {key, href, title, thumb}
    private static final android.util.LruCache<String, android.graphics.Bitmap> VTH = new android.util.LruCache<>(60);

    private void vsRender(org.json.JSONArray arr) throws org.json.JSONException {
        StringBuilder sig = new StringBuilder();
        java.util.ArrayList<String[]> list = new java.util.ArrayList<>();
        for (int i = 0; i < arr.length() && i < 40; i++) {
            org.json.JSONObject o = arr.getJSONObject(i);
            String k = o.optString("k"), im = o.optString("i");
            if (k.startsWith("v")) im = "https://i.ytimg.com/vi/" + k.substring(1) + "/mqdefault.jpg";
            list.add(new String[]{k, o.optString("h"), o.optString("t"), im});
            sig.append(k).append(',');
        }
        String s = sig.toString();
        if (vsRows == null || list.isEmpty() || s.equals(vsSig)) return;
        vsSig = s;
        vsItems = list;
        vsRows.removeAllViews();
        for (int i = 0; i < list.size(); i++) vsRows.addView(vsRow(i, list.get(i)));
    }

    private View vsRow(final int i, final String[] it) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));
        TextView num = new TextView(this);
        num.setText(String.valueOf(i + 1));
        num.setTextColor(0xFFFFFFFF);
        num.setTextSize(17);
        num.setTypeface(null, android.graphics.Typeface.BOLD);
        num.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xFFD81B60);
        num.setBackground(g);
        row.addView(num, new LinearLayout.LayoutParams(dp(34), dp(34)));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(0xFF2A2A2A);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(128), dp(72));
        ip.setMargins(dp(10), 0, dp(10), 0);
        row.addView(iv, ip);
        TextView tv = new TextView(this);
        tv.setText(it[2].isEmpty() ? "…" : it[2]);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(15);
        tv.setMaxLines(3);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> vsPick(i + 1));
        loadVsThumb(it[3], iv);
        return row;
    }

    private void loadVsThumb(final String url, final ImageView iv) {
        if (url == null || !url.startsWith("http")) return;
        iv.setTag(url);
        android.graphics.Bitmap c = VTH.get(url);
        if (c != null) {
            iv.setImageBitmap(c);
            return;
        }
        new Thread(() -> {
            java.net.HttpURLConnection con = null;
            try {
                con = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                con.setConnectTimeout(8000);
                con.setReadTimeout(8000);
                if (con.getResponseCode() != 200) return;
                final android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(con.getInputStream());
                if (bm == null) return;
                VTH.put(url, bm);
                h.post(() -> {
                    if (url.equals(iv.getTag())) iv.setImageBitmap(bm);
                });
            } catch (Exception ignored) {
            } finally {
                if (con != null) con.disconnect();
            }
        }).start();
    }

    private int preMuteVol = -1;

    /** عدد درجات الصوت (إعداد واحد موحّد للسحب والأمر الصوتي). */
    private int volStep() {
        SharedPreferences p = sp();
        int v = p.getInt("vol_deg", 0);
        if (v <= 0) v = p.getInt("vol_vstep", 1);   // ترحيل من الإعداد القديم
        return Math.max(1, Math.min(50, v));
    }

    /**
     * يضبط مستوى الصوت فعليًا ويتحقق منه: بعض الأجهزة تتجاهل setStreamVolume بصمت،
     * فإن لم يتغير المستوى نلجأ إلى adjustStreamVolume درجةً درجة. يرجع المستوى الفعلي بعد التطبيق.
     */
    private int applyVolume(android.media.AudioManager am, int target) {
        final int stream = android.media.AudioManager.STREAM_MUSIC;
        int max = am.getStreamMaxVolume(stream);
        target = Math.max(0, Math.min(max, target));
        try {
            am.setStreamVolume(stream, target, 0);
        } catch (Throwable ignored) {
        }
        int now = am.getStreamVolume(stream);
        if (now != target) {
            try {
                for (int i = 0; i < max + 1 && now != target; i++) {
                    am.adjustStreamVolume(stream, now < target
                            ? android.media.AudioManager.ADJUST_RAISE
                            : android.media.AudioManager.ADJUST_LOWER, 0);
                    int nn = am.getStreamVolume(stream);
                    if (nn == now) break;   // لا تغيير: الجهاز يمنع التعديل
                    now = nn;
                }
            } catch (Throwable ignored) {
            }
            now = am.getStreamVolume(stream);
        }
        return now;
    }

    /** كتم الصوت يحفظ المستوى الحالي، وإلغاء الكتم يعيده. */
    private void voiceMute(boolean mute) {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null) return;
        int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
        int cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
        if (mute) {
            if (cur > 0) preMuteVol = cur;
            applyVolume(am, 0);
            toast("\uD83D\uDD07 تم كتم الصوت");
        } else {
            int v = applyVolume(am, preMuteVol > 0 ? preMuteVol : Math.max(1, max / 3));
            toast("\uD83D\uDD0A " + (max > 0 ? v * 100 / max : 0) + "%");
        }
    }

    private int volDir = 0, volRun = 0;
    private long volAt = 0;

    /** زيادة/إنقاص الصوت بالأمر الصوتي: الخطوة n تعطي n ثم 2n ثم 3n عند تكرار الأمر بنفس الاتجاه خلال 8 ثوانٍ. */
    private void voiceVolume(int dir) {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null) return;
        long now = System.currentTimeMillis();
        volRun = (dir == volDir && now - volAt < 8000) ? volRun + 1 : 1;
        volDir = dir;
        volAt = now;
        int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
        int cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
        int v = applyVolume(am, cur + dir * volStep() * volRun);
        toast((v == 0 ? "\uD83D\uDD07 " : "\uD83D\uDD0A ") + (max > 0 ? v * 100 / max : 0) + "%  (" + v + "/" + max + ")");
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 77) {
            if (res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) ensureVoice();
            else toast("التحكم الصوتي يحتاج صلاحية الميكروفون");
        }
    }

    private int algoMode = 0;

    /** إعداد: السماح للسجل بإعادة بطاقات سبق عرضها (لأن السجل محدود وينفد). */
    private boolean histRepeat() {
        return allowSeen(1);
    }

    /** هل يُسمح لهذا المصدر (1 سجل، 2 مقترحات، 3 اشتراكات) بإعادة بطاقات سبق عرضها؟ */
    private boolean allowSeen(int src) {
        return sp().getBoolean(src == 1 ? "hist_repeat" : src == 2 ? "sugg_repeat" : "subs_repeat", false);
    }

    /** يغيّر ترتيب البطاقات حسب الخوارزمية الحالية (عشوائي / كما هو / معكوس) كي لا يتكرر نفس التسلسل. */
    private void reorderCands() {
        if (algoMode == 0) java.util.Collections.shuffle(cands, rnd);
        else if (algoMode == 2) java.util.Collections.reverse(cands);
    }

    /** اللغة العربية: السحب لليمين = التالي (كتقليب صفحات الكتاب العربي). قابل للعكس من الإعدادات. */
    private boolean isNextSwipe(float dx) {
        boolean rtl = getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("swipe_rtl", true);
        return rtl ? dx > 0 : dx < 0;
    }

    private TextView srcBtn;

    private String srcName(int s) {
        return s == 1 ? "السجل" : s == 3 ? "اشتراكاتي (عشوائي)" : "المقترحات";
    }

    /** يغيّر مصدر البطاقات فورًا ويعيد بناءها دون مغادرة ملء الشاشة. */
    private void chooseSource() {
        final String[] items = {"السجل", "المقترحات", "اشتراكاتي (عشوائي)"};
        int cur = swipeSrc();
        int checked = cur == 1 ? 0 : cur == 3 ? 2 : 1;
        new AlertDialog.Builder(this).setTitle("مصدر البطاقات")
                .setSingleChoiceItems(items, checked, (d, which) -> {
                    int ns = which == 0 ? 1 : which == 1 ? 2 : 3;
                    d.dismiss();
                    if (ns == swipeSrc()) return;
                    sp().edit().putInt("swipe_src", ns).apply();
                    closeBrowse(false);
                    swipeNav(true);
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private String browseCur = null;
    private boolean loadingMore = false;
    private final java.util.ArrayList<Runnable> moreWaiters = new java.util.ArrayList<>();

    private static final String MORE_JS =
            "(function(seed,tok,ep){window.__ytbgRes=null;window.__ytbgTok='';"
            + "try{var C=window.ytcfg;var key=C&&C.get?C.get('INNERTUBE_API_KEY'):'';var ctx=C&&C.get?C.get('INNERTUBE_CONTEXT'):null;"
            + "if(!key||!ctx){window.__ytbgRes='!';return 1;}"
            + "var body={context:ctx};if(tok)body.continuation=tok;else if(ep==='b'){body.browseId=seed;body.params='EgZ2aWRlb3PyBgQKAjoA';}else body.videoId=seed;"
            + "var hd={'Content-Type':'application/json'};"
            + "var cn=C.get('INNERTUBE_CONTEXT_CLIENT_NAME'),cv=C.get('INNERTUBE_CONTEXT_CLIENT_VERSION');"
            + "if(cn)hd['X-YouTube-Client-Name']=String(cn);if(cv)hd['X-YouTube-Client-Version']=String(cv);"
            + "fetch('/youtubei/v1/'+(ep==='b'?'browse':'next')+'?key='+encodeURIComponent(key)+'&prettyPrint=false',{method:'POST',credentials:'include',headers:hd,body:JSON.stringify(body)})"
            + ".then(function(r){return r.json()}).then(function(j){"
            + "var m={},order=[],nt='';var SKIP={reelItemRenderer:1,shortsLockupViewModel:1,reelShelfRenderer:1,reelWatchEndpoint:1};"
            + "function tx(t){if(!t)return'';if(typeof t==='string')return t;if(t.simpleText)return t.simpleText;if(t.runs)return t.runs.map(function(r){return r.text}).join('');if(t.content)return t.content;return'';}"
            + "function add(id,t){if(typeof id!=='string'||!/^[A-Za-z0-9_-]{11}$/.test(id))return;if(!(id in m)){m[id]=t||'';order.push(id);}else if(t&&t.length>m[id].length)m[id]=t;}"
            + "function w(o,d){if(!o||typeof o!=='object'||d>60)return;"
            + "if(Array.isArray(o)){for(var i=0;i<o.length;i++)w(o[i],d+1);return;}"
            + "if(!nt&&o.continuationCommand&&o.continuationCommand.token)nt=o.continuationCommand.token;"
            + "var lm=o.metadata&&o.metadata.lockupMetadataViewModel;"
            + "if(o.contentId&&lm)add(o.contentId,tx(lm.title));"
            + "else if(o.videoId&&(o.title||o.headline))add(o.videoId,tx(o.title)||tx(o.headline));"
            + "for(var k in o){if(SKIP[k])continue;w(o[k],d+1);}}"
            + "w(j,0);"
            + "var out=[];for(var i=0;i<order.length;i++)out.push(order[i]+String.fromCharCode(1)+String(m[order[i]]).replace(/[\\r\\n]+/g,' '));"
            + "window.__ytbgTok=nt;window.__ytbgRes=out.length?out.join(String.fromCharCode(2)):'-';"
            + "}).catch(function(){window.__ytbgRes='-'});}catch(e){window.__ytbgRes='-'}return 1;})";

    private static final Pattern TOK = Pattern.compile("[A-Za-z0-9_%=+/.-]{10,4000}");
    private String moreTok = null;
    private final java.util.HashSet<String> expanded = new java.util.HashSet<>();
    private boolean userWait = false;

    private int mergeSugg(String val, String cur) {
        return mergeRaw(unjson(val), cur);
    }

    private int mergeRaw(String raw, String cur) {
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (String[] c : cands) seen.add(c[0]);
        int add = 0;
        for (String en : raw.split("\\x02")) {
            String[] f = en.split("\\x01", 2);
            if (f.length >= 1 && f[0].length() == 11 && !f[0].equals(cur) && (allowSeen(2) || !seenSub.contains(f[0])) && seen.add(f[0])) {
                cands.add(new String[]{f[0], f.length == 2 ? f[1] : ""});
                add++;
            }
        }
        return add;
    }

    /** يجلب بطاقات جديدة فعلًا من واجهة يوتيوب نفسها (متابعة المقترحات ثم مقترحات آخر فيديو محمّل) دون تكرار. */
    private void loadMore(final String cur, final Runnable done) {
        final WebView w = web;
        if (w == null) return;
        if (done != null) moreWaiters.add(done);
        if (loadingMore) return;
        loadingMore = true;
        moreAttempt(w, cur, 0, 0);
    }

    private void finishMore() {
        loadingMore = false;
        java.util.ArrayList<Runnable> ws = new java.util.ArrayList<>(moreWaiters);
        moreWaiters.clear();
        for (Runnable r : ws) r.run();
    }

    private void moreAttempt(final WebView w, final String cur, final int attempt, final int added) {
        if (web != w) {
            loadingMore = false;
            moreWaiters.clear();
            return;
        }
        if (added >= 8 || attempt >= 6) {
            finishMore();
            return;
        }
        String seed = "";
        String tok = moreTok != null && TOK.matcher(moreTok).matches() ? moreTok : "";
        if (tok.isEmpty()) {
            for (int i = cands.size() - 1; i >= 0 && seed.isEmpty(); i--) {
                if (expanded.add(cands.get(i)[0])) seed = cands.get(i)[0];
            }
            if (seed.isEmpty()) {
                finishMore();
                return;
            }
        }
        w.evaluateJavascript(MORE_JS + "('" + seed + "','" + tok + "','n')", null);
        pollMore(w, cur, attempt, added, 20);
    }

    private void pollMore(final WebView w, final String cur, final int attempt, final int added, final int tries) {
        h.postDelayed(() -> {
            if (web != w) {
                loadingMore = false;
                moreWaiters.clear();
                return;
            }
            w.evaluateJavascript("(window.__ytbgRes||'')+'|~|'+(window.__ytbgTok||'')", v -> {
                String x = unjson(v);
                if (x.equals("|~|")) {
                    if (tries > 0) {
                        pollMore(w, cur, attempt, added, tries - 1);
                    } else {
                        moreTok = null;
                        moreAttempt(w, cur, attempt + 1, added);
                    }
                    return;
                }
                int k = x.lastIndexOf("|~|");
                String res = k >= 0 ? x.substring(0, k) : x;
                String tk = k >= 0 ? x.substring(k + 3) : "";
                if (res.equals("!")) {
                    // لا توجد إعدادات يوتيوب في الصفحة: نرجع لطريقة التمرير القديمة مرة واحدة
                    w.evaluateJavascript("window.scrollTo(0,document.documentElement.scrollHeight)", null);
                    h.postDelayed(() -> w.evaluateJavascript(SUGG_JS, val -> {
                        mergeSugg(val, cur);
                        w.evaluateJavascript("window.scrollTo(0,0)", null);
                        finishMore();
                    }), 1400);
                    return;
                }
                int n = res.equals("-") ? 0 : mergeRaw(res, cur);
                moreTok = tk.isEmpty() ? null : tk;
                moreAttempt(w, cur, attempt + 1, added + n);
            });
        }, 400);
    }

    // ---------- المصدر 3: اشتراكات محلية عشوائية بلا تكرار (حتى بعد الخروج والدخول) ----------
    private final java.util.Random rnd = new java.util.Random();
    private final java.util.ArrayList<String[]> subPool = new java.util.ArrayList<>();
    private final java.util.LinkedHashSet<String> seenSub = new java.util.LinkedHashSet<>();
    private final java.util.HashMap<String, String> chTok = new java.util.HashMap<>();
    private final java.util.ArrayList<String[]> rssTodo = new java.util.ArrayList<>();
    private final java.util.ArrayList<Runnable> subWaiters = new java.util.ArrayList<>();
    private boolean subLoading = false, browseDead = false;
    private int subGen = 0;

    private SharedPreferences sp() {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE);
    }

    private void loadSeen() {
        seenSub.clear();
        for (String e : sp().getString("seen_sub", "").split("\n")) if (e.length() == 11) seenSub.add(e);
    }

    private void saveSeen() {
        while (seenSub.size() > 5000) {
            java.util.Iterator<String> it = seenSub.iterator();
            it.next();
            it.remove();
        }
        StringBuilder sb = new StringBuilder();
        for (String s : seenSub) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(s);
        }
        sp().edit().putString("seen_sub", sb.toString()).apply();
    }

    /** يختار بطاقة عشوائية من المخزون لم تُعرض من قبل أبدًا، ويحفظها كمعروضة بشكل دائم. */
    private boolean pickRandom(String cur) {
        while (!subPool.isEmpty()) {
            String[] e = subPool.remove(rnd.nextInt(subPool.size()));
            if ((!allowSeen(3) && seenSub.contains(e[0])) || e[0].equals(cur)) continue;
            seenSub.add(e[0]);
            saveSeen();
            cands.add(e);
            return true;
        }
        return false;
    }

    private void addPool(java.util.List<String[]> vids, String cur) {
        java.util.HashSet<String> have = new java.util.HashSet<>();
        for (String[] p : subPool) have.add(p[0]);
        for (String[] c : cands) have.add(c[0]);
        for (String[] v : vids) {
            if (v.length < 2 || v[0].length() != 11 || v[0].equals(cur) || (!allowSeen(3) && seenSub.contains(v[0]))
                    || !have.add(v[0])) continue;
            subPool.add(new String[]{v[0], v[1]});
        }
    }

    private void startSubs(final String cur) {
        subGen++;
        loadSeen();
        subPool.clear();
        chTok.clear();
        rssTodo.clear();
        browseDead = false;
        java.util.List<String[]> subs = LibraryActivity.readSubs(sp());
        if (subs.isEmpty()) {
            toast("لا توجد اشتراكات محلية. أضف قنوات من المكتبة أولًا");
            if (web != null) web.evaluateJavascript(RESUME_JS, null);
            return;
        }
        java.util.Collections.shuffle(subs, rnd);
        rssTodo.addAll(subs);
        toast("جارٍ جلب فيديوهات اشتراكاتك…");
        refillSubs(cur, () -> {
            if (fsView == null) return;
            if (pickRandom(cur)) {
                startBrowse();
                if (subPool.size() < 8) refillSubs(cur, null);
            } else {
                toast("لا توجد فيديوهات جديدة غير معروضة من اشتراكاتك");
                if (web != null) web.evaluateJavascript(RESUME_JS, null);
            }
        });
    }

    private void refillSubs(final String cur, Runnable done) {
        if (done != null) subWaiters.add(done);
        if (subLoading) return;
        subLoading = true;
        subStep(cur, subGen, 0);
    }

    private void finishSubs() {
        subLoading = false;
        java.util.ArrayList<Runnable> ws = new java.util.ArrayList<>(subWaiters);
        subWaiters.clear();
        for (Runnable r : ws) r.run();
    }

    private void subStep(final String cur, final int gen, final int tries) {
        if (gen != subGen || web == null) {
            subLoading = false;
            subWaiters.clear();
            return;
        }
        if (subPool.size() >= 8 || tries >= 6) {
            finishSubs();
            return;
        }
        if (!rssTodo.isEmpty()) {
            final java.util.ArrayList<String[]> batch = new java.util.ArrayList<>();
            for (int i = 0; i < 10 && !rssTodo.isEmpty(); i++) batch.add(rssTodo.remove(rssTodo.size() - 1));
            new Thread(() -> {
                final java.util.ArrayList<String[]> got = new java.util.ArrayList<>();
                java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(5);
                java.util.ArrayList<java.util.concurrent.Future<java.util.List<String[]>>> fs = new java.util.ArrayList<>();
                for (final String[] ch : batch) {
                    fs.add(ex.submit(() -> LibraryActivity.fetch(ch[0], ch[1])));
                }
                for (java.util.concurrent.Future<java.util.List<String[]>> f : fs) {
                    try {
                        for (String[] v : f.get()) if (!"1".equals(v.length > 4 ? v[4] : "0")) got.add(new String[]{v[0], v[1]});
                    } catch (Exception ignored) {
                    }
                }
                ex.shutdown();
                h.post(() -> {
                    if (gen != subGen) {
                        subLoading = false;
                        subWaiters.clear();
                        return;
                    }
                    addPool(got, cur);
                    subStep(cur, gen, tries + 1);
                });
            }).start();
            return;
        }
        if (browseDead) {
            finishSubs();
            return;
        }
        // مرحلة التصفح العميق: فيديوهات أقدم من قنوات عشوائية عبر واجهة يوتيوب نفسها (بلا نهاية تقريبًا)
        java.util.ArrayList<String[]> alive = new java.util.ArrayList<>();
        for (String[] c : LibraryActivity.readSubs(sp())) if (!"!".equals(chTok.get(c[0]))) alive.add(c);
        if (alive.isEmpty()) {
            finishSubs();
            return;
        }
        final String id = alive.get(rnd.nextInt(alive.size()))[0];
        String t = chTok.get(id);
        final String tok = t != null && TOK.matcher(t).matches() ? t : "";
        web.evaluateJavascript(MORE_JS + "('" + id + "','" + tok + "','b')", null);
        pollSubBrowse(cur, gen, tries, id, 20);
    }

    private void pollSubBrowse(final String cur, final int gen, final int tries, final String id, final int left) {
        h.postDelayed(() -> {
            if (gen != subGen || web == null) {
                subLoading = false;
                subWaiters.clear();
                return;
            }
            web.evaluateJavascript("(window.__ytbgRes||'')+'|~|'+(window.__ytbgTok||'')", v -> {
                String x = unjson(v);
                if (x.equals("|~|")) {
                    if (left > 0) {
                        pollSubBrowse(cur, gen, tries, id, left - 1);
                    } else {
                        chTok.put(id, "!");
                        subStep(cur, gen, tries + 1);
                    }
                    return;
                }
                int k = x.lastIndexOf("|~|");
                String res = k >= 0 ? x.substring(0, k) : x;
                String tk = k >= 0 ? x.substring(k + 3) : "";
                if (res.equals("!")) {
                    browseDead = true;
                    finishSubs();
                    return;
                }
                if (res.equals("-")) {
                    chTok.put(id, "!");
                } else {
                    java.util.ArrayList<String[]> l = new java.util.ArrayList<>();
                    for (String en : res.split("\\x02")) {
                        String[] f = en.split("\\x01", 2);
                        if (f.length >= 1 && f[0].length() == 11) l.add(new String[]{f[0], f.length == 2 ? f[1] : ""});
                    }
                    addPool(l, cur);
                    chTok.put(id, tk.isEmpty() ? "!" : tk);
                }
                subStep(cur, gen, tries + 1);
            });
        }, 400);
    }

    private void startBrowse() {
        if (fsView == null || fsBox == null) return;
        if (cands.isEmpty()) {
            toast(swipeSrc() == 1 ? "لا توجد فيديوهات جديدة غير معروضة في السجل، غيّر المصدر" : "لا توجد مقترحات جديدة غير معروضة الآن");
            if (web != null) web.evaluateJavascript(RESUME_JS, null);
            return;
        }
        cIdx = 0;
        final int red = 0xFFE5384D;
        browseView = new FrameLayout(this);
        browseView.setBackgroundColor(0xF2000000);
        bImg = new ImageView(this);
        bImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        il.topMargin = dp(16);
        il.bottomMargin = dp(150);
        browseView.addView(bImg, il);
        // زر إلغاء ظاهر في الزاوية العليا أيضًا (يغلق البطاقات ويكمل الفيديو)
        TextView xBtn = iconBtn("\u2715", Color.WHITE, v -> closeBrowse(true));
        xBtn.setTextSize(22);
        GradientDrawable xg = new GradientDrawable();
        xg.setShape(GradientDrawable.OVAL);
        xg.setColor(0x66000000);
        xBtn.setBackground(xg);
        FrameLayout.LayoutParams xl = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END);
        xl.topMargin = dp(14);
        xl.setMarginEnd(dp(18));
        browseView.addView(xBtn, xl);
        // زر تغيير مصدر البطاقات (يظهر مع البطاقات): سجل / مقترحات / اشتراكاتي عشوائي
        srcBtn = iconBtn("", Color.WHITE, v -> chooseSource());
        srcBtn.setTextSize(14);
        srcBtn.setPadding(dp(16), 0, dp(16), 0);
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(0x66000000);
        sg.setCornerRadius(dp(24));
        srcBtn.setBackground(sg);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48),
                Gravity.TOP | Gravity.START);
        sl.topMargin = dp(14);
        sl.setMarginStart(dp(18));
        browseView.addView(srcBtn, sl);
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(24), 0, dp(24), dp(14));
        bTitle = label("", 17, Color.WHITE, true);
        bTitle.setGravity(Gravity.CENTER);
        bTitle.setMaxLines(2);
        bTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bottom.addView(bTitle);
        bInfo = label("", 12, 0xFFBBBBBB, false);
        bInfo.setGravity(Gravity.CENTER);
        bottom.addView(bInfo);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        TextView close = iconBtn("\u2715  إلغاء", Color.WHITE, v -> closeBrowse(true));
        close.setTextSize(15);
        GradientDrawable cg = new GradientDrawable();
        cg.setColor(0x44FFFFFF);
        cg.setCornerRadius(dp(22));
        close.setBackground(cg);
        TextView play = iconBtn("\u25B6  تشغيل", Color.WHITE, v -> playCandidate());
        play.setTextSize(16);
        GradientDrawable pg = new GradientDrawable();
        pg.setColor(red);
        pg.setCornerRadius(dp(22));
        play.setBackground(pg);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(dp(130), dp(44));
        l1.setMarginEnd(dp(14));
        row.addView(close, l1);
        row.addView(play, new LinearLayout.LayoutParams(dp(150), dp(44)));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = dp(10);
        bottom.addView(row, rl);
        browseView.addView(bottom, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        final float[] dn = new float[1];
        browseView.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                dn[0] = e.getX();
            } else if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                float dx = e.getX() - dn[0];
                if (Math.abs(dx) > dp(80)) browseMove(isNextSwipe(dx) ? 1 : -1);
            }
            return true;
        });
        fsBox.addView(browseView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        updateBrowse();
    }

    private void browseMove(int d) {
        if (cands.isEmpty()) return;
        int n = cIdx + d;
        if (d > 0 && swipeSrc() == 3) {
            if (n >= cands.size()) {
                if (pickRandom(browseCur)) {
                    cIdx = cands.size() - 1;
                    updateBrowse();
                    if (subPool.size() < 5) refillSubs(browseCur, null);
                    return;
                }
                if (userWait) {
                    toast("جارٍ جلب فيديوهات جديدة…");
                    return;
                }
                userWait = true;
                toast("جارٍ جلب فيديوهات جديدة…");
                refillSubs(browseCur, () -> {
                    userWait = false;
                    if (browseView == null) return;
                    if (pickRandom(browseCur)) {
                        cIdx = cands.size() - 1;
                        updateBrowse();
                    } else {
                        toast("لا توجد فيديوهات جديدة الآن، اسحب مرة أخرى للمحاولة");
                    }
                });
                return;
            }
        }
        if (d > 0 && swipeSrc() == 2) {
            if (n >= cands.size()) {
                if (userWait) {
                    toast("جارٍ تحميل بطاقات جديدة…");
                    return;
                }
                userWait = true;
                final int from = cands.size();
                toast("جارٍ تحميل بطاقات جديدة…");
                loadMore(browseCur, () -> {
                    userWait = false;
                    if (browseView == null) return;
                    if (cands.size() > from) {
                        cIdx = from;
                        updateBrowse();
                    } else {
                        toast("لا توجد بطاقات جديدة الآن، اسحب مرة أخرى للمحاولة");
                    }
                });
                return;
            }
            if (n >= cands.size() - 6) loadMore(browseCur, null); // تحميل مسبق قبل الوصول للنهاية
        }
        if (n < 0) n = cands.size() - 1;
        else if (n >= cands.size() && swipeSrc() == 1 && histRepeat()) n = 0;
        else if (n >= cands.size()) {
            toast("انتهت البطاقات غير المعروضة في هذا المصدر، غيّر المصدر");
            return;
        }
        cIdx = n;
        updateBrowse();
    }

    private void updateBrowse() {
        if (browseView == null || cIdx >= cands.size()) return;
        String[] c = cands.get(cIdx);
        if (seenSub.add(c[0])) saveSeen();   // أي بطاقة تظهر من أي مصدر لا تعود أبدًا
        bTitle.setText(c[1].isEmpty() ? c[0] : c[1]);
        bInfo.setText((cIdx + 1) + " / " + cands.size() + "  \u2022  " + srcName(swipeSrc())
                + "  \u2022  اسحب أو استخدم الريموت \u23EE \u23ED  (\u25B6 تشغيل)");
        if (srcBtn != null) srcBtn.setText("\u21C4  " + srcName(swipeSrc()));
        bImg.setImageBitmap(null);
        loadBrowseThumb(c[0]);
    }

    private void loadBrowseThumb(final String id) {
        bImg.setTag(id);
        android.graphics.Bitmap c = BTH.get(id);
        if (c != null) {
            bImg.setImageBitmap(c);
            return;
        }
        final ImageView target = bImg;
        new Thread(() -> {
            java.net.HttpURLConnection con = null;
            try {
                con = (java.net.HttpURLConnection) new java.net.URL("https://i.ytimg.com/vi/" + id + "/hqdefault.jpg").openConnection();
                con.setConnectTimeout(8000);
                con.setReadTimeout(8000);
                if (con.getResponseCode() != 200) return;
                final android.graphics.Bitmap b = android.graphics.BitmapFactory.decodeStream(con.getInputStream());
                if (b == null) return;
                BTH.put(id, b);
                h.post(() -> {
                    if (id.equals(target.getTag())) target.setImageBitmap(b);
                });
            } catch (Exception ignored) {
            } finally {
                if (con != null) con.disconnect();
            }
        }).start();
    }

    private void closeBrowse(boolean resume) {
        if (browseView != null && fsBox != null) fsBox.removeView(browseView);
        browseView = null;
        if (resume && web != null) web.evaluateJavascript(RESUME_JS, null);
    }

    /** يشغّل الفيديو المعروض ثم يعيد الدخول لملء الشاشة تلقائيًا بلمسة حقيقية تُرسَل للصفحة. */
    private void playCandidate() {
        if (cIdx >= cands.size() || web == null) return;
        final String id = cands.get(cIdx)[0];
        pendingFsId = null;
        closeBrowse(false);
        if (fsView != null && !pseudoFs) exitFullscreen();
        if (id.matches("[A-Za-z0-9_-]{11}")) {
            // replace بدل loadUrl حتى لا يتراكم سجل التصفح (زر الرجوع يخرج بسهولة بعد استخدام البطاقات)
            web.evaluateJavascript("location.replace('https://m.youtube.com/watch?v=" + id + "')", null);
        } else {
            web.loadUrl("https://m.youtube.com/watch?v=" + id);
        }
        // نبقى في ملء الشاشة المحلي: لا خروج ولا دخول ولا نقرات تلقائية، فيستمر السحب بلا انقطاع
        if (!pseudoFs) enterPseudoFullscreen();
    }

    private final Runnable fsAttempt = new Runnable() {
        @Override
        public void run() {
            if (web == null || pendingFsId == null || fsView != null) return;
            String cur = PlayerService.parseVideoId(web.getUrl());
            if (!pendingFsId.equals(cur)) {
                retryFs();
                return;
            }
            web.evaluateJavascript(RECT_JS, val -> {
                String[] p = unjson(val).split(",");
                if (p.length < 3 || web == null || pendingFsId == null) {
                    retryFs();
                    return;
                }
                try {
                    final float x = Float.parseFloat(p[0]) * Float.parseFloat(p[2]);
                    final float y = Float.parseFloat(p[1]) * Float.parseFloat(p[2]);
                    long t = android.os.SystemClock.uptimeMillis();
                    android.view.MotionEvent d = android.view.MotionEvent.obtain(t, t,
                            android.view.MotionEvent.ACTION_DOWN, x, y, 0);
                    web.dispatchTouchEvent(d);
                    d.recycle();
                    h.postDelayed(() -> {
                        if (web == null) return;
                        long t2 = android.os.SystemClock.uptimeMillis();
                        android.view.MotionEvent u = android.view.MotionEvent.obtain(t2 - 60, t2,
                                android.view.MotionEvent.ACTION_UP, x, y, 0);
                        web.dispatchTouchEvent(u);
                        u.recycle();
                        h.postDelayed(() -> {
                            if (web != null) web.evaluateJavascript(FS_JS, null);
                        }, 150);
                        h.postDelayed(() -> {
                            if (fsView == null) retryFs();
                        }, 1500);
                    }, 60);
                } catch (Exception ex) {
                    retryFs();
                }
            });
        }
    };

    /** ملء شاشة «زائف» مضمون: يملأ WebView الشاشة ويُكبَّر المشغّل بـCSS، فلا حاجة لصلاحية ملء الشاشة من الصفحة ولا لمحاولات نقر متكررة. */
    private static final String PSEUDO_JS =
            "(function(mode){var ID='__ytbgps';var st=document.getElementById(ID);"
            + "var old=document.querySelectorAll('[data-ytbgps]');for(var i=0;i<old.length;i++)old[i].removeAttribute('data-ytbgps');"
            + "if(!mode){if(st)st.remove();document.documentElement.classList.remove('ytbgps');window.__ytbgP=0;window.__ytbgU=0;return 1;}"
            + "var v=document.querySelector('video');if(!v)return 0;"
            + "var c=v.closest('.html5-video-player')||v.closest('#player')||v.parentElement;if(!c)return 0;"
            + "var e=c.parentElement;while(e&&e!==document.documentElement){e.setAttribute('data-ytbgps','a');e=e.parentElement;}"
            + "c.setAttribute('data-ytbgps','c');"
            + "e=v.parentElement;while(e&&e!==c){e.setAttribute('data-ytbgps','m');e=e.parentElement;}"
            + "v.setAttribute('data-ytbgps','v');"
            + "document.documentElement.classList.add('ytbgps');"
            + "if(!st){st=document.createElement('style');st.id=ID;(document.head||document.documentElement).appendChild(st);}"
            + "st.textContent='html.ytbgps,html.ytbgps body{overflow:hidden!important;background:#000!important}'"
            + "+'[data-ytbgps=a],[data-ytbgps=m]{transform:none!important;filter:none!important;contain:none!important;will-change:auto!important;perspective:none!important}'"
            + "+'[data-ytbgps=a]{overflow:visible!important}'"
            + "+'[data-ytbgps=c]{position:fixed!important;top:0!important;left:0!important;right:0!important;bottom:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;margin:0!important;z-index:2147483647!important;background:#000!important}'"
            + "+'[data-ytbgps=v]{position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;margin:0!important;transform:none!important;object-fit:'+(mode===2?'cover':'contain')+'!important}';"
            + "if(%P%&&(window.__ytbgU=(window.__ytbgU||0)+1)<=8){try{if(c.unMute)c.unMute();if(v.muted)v.muted=false;if(v.volume===0)v.volume=1;}catch(x){}}"
            + "if(%P%&&!window.__ytbgP){window.__ytbgP=1;try{var pr=v.play();if(pr&&pr.catch)pr.catch(function(){});}catch(x){}}"
            + "return 1;})(%M%)";

    private boolean pseudoFs = false;
    private final Runnable pseudoTick = new Runnable() {
        @Override
        public void run() {
            if (!pseudoFs || web == null) return;
            web.evaluateJavascript(PSEUDO_JS.replace("%M%", fsFill() ? "2" : "1").replace("%P%", "1"), null);
            h.postDelayed(this, 1200);
        }
    };

    private void enterPseudoFullscreen() {
        if (web == null || fsView != null) return;
        pseudoFs = true;
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        holder.removeView(web);
        enterFullscreen(web, null);
        h.removeCallbacks(pseudoTick);
        h.post(pseudoTick);
    }

    private void retryFs() {
        if (pendingFsId == null) return;
        if (++fsTries < 12) {
            h.postDelayed(fsAttempt, 800);
        } else {
            pendingFsId = null;
            toast("اضغط زر التوسيع للدخول لملء الشاشة");
        }
    }

    /** يخفي/يُظهر تبويب «أنت» (المكتبة) في الشريط السفلي بجانب Shorts. %ON% تُستبدل بـ1 أو 0. */
    private static final String YOU_JS =
            "(function(){var on=%ON%;var it=document.querySelectorAll('ytm-pivot-bar-item-renderer,yt-pivot-bar-item-renderer');"
            + "for(var i=0;i<it.length;i++){var e=it[i];var a=e.querySelector('a');var hr=a?(a.getAttribute('href')||''):'';"
            + "var t=(e.textContent||'').replace(/\\s+/g,' ').trim();"
            + "var you=/\\/feed\\/(you|library)/.test(hr)||t==='\u0623\u0646\u062A'||t==='You'||t==='\u0627\u0644\u0645\u0643\u062A\u0628\u0629'||!!e.querySelector('.pivot-library');"
            + "if(!you)continue;if(on)e.style.setProperty('display','none','important');else e.style.removeProperty('display');}})();";
    private int youTick = 0;

    /** يخفي/يُظهر تبويب «الاشتراكات» في الشريط السفلي. %ON% تُستبدل بـ1 أو 0. */
    private static final String SUBS_JS =
            "(function(){var on=%ON%;var it=document.querySelectorAll('ytm-pivot-bar-item-renderer,yt-pivot-bar-item-renderer');"
            + "for(var i=0;i<it.length;i++){var e=it[i];var a=e.querySelector('a');var hr=a?(a.getAttribute('href')||''):'';"
            + "var t=(e.textContent||'').replace(/\\s+/g,' ').trim();"
            + "var subs=/\\/feed\\/subscriptions/.test(hr)||t==='\u0627\u0644\u0627\u0634\u062A\u0631\u0627\u0643\u0627\u062A'||t==='Subscriptions'||!!e.querySelector('.pivot-subs');"
            + "if(!subs)continue;if(on)e.style.setProperty('display','none','important');else e.style.removeProperty('display');}})();";

    /** يتحكم بحجم خط عناوين الفيديوهات (قوائم + صفحة المشاهدة). %L% و%W% بالبكسل. */
    private static final String TITLE_JS =
            "(function(){var id='__ytbgtitle';var s=document.getElementById(id);var L='%L%',W='%W%',F='%F%',B='%B%';"
            + "if(L===''&&F===''&&B===''){if(s)s.remove();return;}"
            + "if(!s){s=document.createElement('style');s.id=id;(document.head||document.documentElement).appendChild(s);}"
            + "var l='[class*=media-item-headline],[class*=lockup-metadata-view-model-wiz__title],[class*=lockup-metadata-view-model__title],[class*=lockup-metadata-view-model-wiz__heading],ytm-compact-video-renderer h4,ytm-video-with-context-renderer h3,ytm-video-with-context-renderer h4';"
            + "var w='[class*=slim-video-information-title],[class*=slim-video-metadata-title]';"
            + "function g(q){return q.split(',').map(function(x){return x+','+x+' *';}).join(',');}"
            + "var ex=(F?'font-family:'+F+',sans-serif!important;':'')+(B?'font-weight:'+B+'!important;':'');"
            + "var all=F?'html,body,body *:not(svg):not(path){font-family:'+F+',sans-serif!important}':'';"
            + "s.textContent=all+g(l)+'{'+(L?'font-size:'+L+'px!important;line-height:1.45!important;':'')+ex+'}'"
            + "+g(w)+'{'+(W?'font-size:'+W+'px!important;line-height:1.4!important;':'')+ex+'}';})();";

    /** يضبط حجم نص الفيديوهات المقترحة نسبيًا من حجمها الأصلي: %T% للعنوان و%M% للتفاصيل (نسبة مئوية). */
    private static final String SCALE_JS =
            "(function(){var T=%T%,M=%M%;"
            + "var TS='[class*=media-item-headline],[class*=lockup-metadata-view-model-wiz__title],[class*=lockup-metadata-view-model__title],[class*=lockup-metadata-view-model-wiz__heading],ytm-compact-video-renderer h4,ytm-video-with-context-renderer h3,ytm-video-with-context-renderer h4';"
            + "var MS='[class*=media-item-metadata],[class*=lockup-metadata-view-model-wiz__metadata],[class*=lockup-metadata-view-model__metadata],ytm-compact-video-renderer .subhead,ytm-video-with-context-renderer .subhead,[class*=badge-and-byline],[class*=byline]';"
            + "function run(sel,p,tag){var roots=document.querySelectorAll(sel);"
            + "for(var i=0;i<roots.length;i++){var els=[roots[i]].concat(Array.prototype.slice.call(roots[i].querySelectorAll('*')));"
            + "for(var j=0;j<els.length;j++){var e=els[j];if(e.namespaceURI&&e.namespaceURI.indexOf('svg')>=0)continue;"
            + "var o=e.getAttribute('data-ytbg-o');"
            + "if(p===100){if(o!==null){e.style.removeProperty('font-size');e.removeAttribute('data-ytbg-o');}continue;}"
            + "if(o===null){o=parseFloat(getComputedStyle(e).fontSize);if(!o)continue;e.setAttribute('data-ytbg-o',o);}"
            + "e.style.setProperty('font-size',(parseFloat(o)*p/100).toFixed(2)+'px','important');}}}"
            + "run(MS,M,'m');run(TS,T,'t');})();";

    /** نمط الترجمة: %P% نسبة الحجم، %C% اللون، %B% الخلفية (فارغ = دون تغيير). */
    private static final String CAP_JS =
            "(function(p,c,b){var id='__ytbgcap';var s=document.getElementById(id);"
            + "if(p===100&&c===''&&b===''){if(s)s.remove();return;}"
            + "if(!s){s=document.createElement('style');s.id=id;(document.head||document.documentElement).appendChild(s);}"
            + "var q='.ytp-caption-segment,.caption-visual-line,.captions-text,.caption-window span';"
            + "s.textContent=q+'{'+(p!==100?'font-size:'+(16*p/100)+'px!important;line-height:1.35!important;':'')"
            + "+(c?'color:'+c+'!important;':'')+(b?'background:'+b+'!important;':'')+'}';})(%P%,'%C%','%B%');";

    /**
     * يمنع ظهور الترجمة (CC) تلقائيًا: إن كانت مفعّلة دون أن يلمسها المستخدم في هذا الفيديو تُطفأ خلال أول 20 ثانية.
     * أي نقر حقيقي على زر/قائمة الترجمة أو ضغط C يوقف التدخل لهذا الفيديو فتبقى كما اختارها المستخدم.
     */
    private static final String NOCC_JS =
            "(function(on){var w=window;w.__ytbgNoCC=on;if(w.__ytbgCCInit)return;w.__ytbgCCInit=1;"
            + "var vid='',manual=false,t0=0;"
            + "function gid(){try{return new URLSearchParams(location.search).get('v')||'';}catch(e){return '';}}"
            + "document.addEventListener('click',function(e){if(!e.isTrusted)return;var t=e.target;if(!t||!t.closest)return;"
            + "var m=t.closest('.ytp-menuitem,.ytp-subtitles-button,[aria-label*=ترجمة],[aria-label*=ubtitle],[aria-label*=aption]');"
            + "if(m&&(m.matches('.ytp-subtitles-button,[aria-label*=ترجمة],[aria-label*=ubtitle],[aria-label*=aption]')"
            + "||/ترجمة|ubtitle|aption|CC/i.test(m.textContent||'')))manual=true;},true);"
            + "document.addEventListener('keydown',function(e){if(!e.isTrusted||e.ctrlKey||e.metaKey||e.altKey)return;"
            + "if(e.key!=='c'&&e.key!=='C')return;var t=e.target;"
            + "if(t&&(/^(INPUT|TEXTAREA)$/.test(t.tagName)||t.isContentEditable))return;manual=true;},true);"
            + "setInterval(function(){try{if(!w.__ytbgNoCC)return;var v=gid();"
            + "if(v!==vid){vid=v;manual=false;t0=Date.now();}"
            + "if(!v||manual||Date.now()-t0>20000)return;"
            + "var p=document.getElementById('movie_player');if(!p||!p.getOption||!p.setOption)return;"
            + "var tr=p.getOption('captions','track');if(tr&&tr.languageCode)p.setOption('captions','track',{});"
            + "}catch(e){}},500);})(%ON%);";

    private boolean noAutoCc() {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("cap_noauto", true);
    }

    private void applyNoAutoCc() {
        if (web != null) web.evaluateJavascript(NOCC_JS.replace("%ON%", noAutoCc() ? "true" : "false"), null);
    }

    /**
     * «تشغيل مباشر في النافذة المصغّرة»: النقر على أي فيديو لا يفتح صفحته بل يُرسَل للنافذة المصغّرة فورًا.
     * التواصل بلا جسر جافا: السكربت يوجّه الصفحة إلى ytbgplay://play/<ID> فيلتقطه shouldOverrideUrlLoading ويُلغي التنقل.
     */
    private static final String DIRECT_JS =
            "(function(on){var w=window;w.__ytbgDirect=on;if(w.__ytbgDInit)return;w.__ytbgDInit=1;"
            + "document.addEventListener('click',function(e){if(!w.__ytbgDirect||!e.isTrusted)return;"
            + "var t=e.target;if(!t||!t.closest)return;var a=t.closest('a[href]');if(!a)return;"
            + "var h=a.getAttribute('href')||'';"
            + "var m=h.match(/^(?:https?:\\/\\/(?:m\\.|www\\.)?youtube\\.com)?\\/watch\\?(?:[^#]*&)?v=([A-Za-z0-9_-]{11})/);"
            + "if(!m)return;var l=h.match(/[?&]list=([A-Za-z0-9_-]{10,64})/);"
            + "e.preventDefault();e.stopPropagation();e.stopImmediatePropagation();"
            + "location.href='ytbgplay://play/'+m[1]+(l?'?list='+l[1]:'');},true);})(%ON%);";

    private static final String LQ_JS =
            "(function(L,P,B){var w=window;w.__lbL=L;w.__lbP=P;w.__lbB=B;if(w.__lbI)return;w.__lbI=1;"
            + "function f(){var q=w.__lbL;var p=document.getElementById('movie_player');"
            + "if(q&&p&&p.setPlaybackQualityRange){try{p.setPlaybackQualityRange(q,q);}catch(e){}try{p.setPlaybackQuality(q);}catch(e){}}"
            + "var v=document.querySelector('video');if(!w.__lbP||!v||!(v.duration>0))return;"
            + "var a=0,n=Date.now(),i;for(i=0;i<v.buffered.length;i++){if(v.buffered.start(i)<=v.currentTime+0.5&&v.buffered.end(i)>=v.currentTime)a=v.buffered.end(i)-v.currentTime;}"
            + "var full=v.buffered.length&&v.buffered.end(v.buffered.length-1)>=v.duration-1;"
            + "if(w.__lbW){if(!v.paused&&n-w.__lbT>1500){w.__lbW=0;w.__lbG=n+15000;}"
            + "else if(a>=w.__lbB||full){w.__lbW=0;var r=v.play();if(r&&r.catch)r.catch(function(){});}}"
            + "else if(!v.paused&&(v.readyState<3||a<3)&&n>(w.__lbG||0)){w.__lbW=1;w.__lbT=n;v.pause();}}"
            + "setInterval(f,1000);f();})('%Q%',%P%,%B%);";

    /** يطبّق سقف الجودة (الصبيب الضعيف) على مشغّل الصفحة، ويحجب الصور في وضع 2G. */
    private void applyLowBw() {
        if (web == null) return;
        int l = LowBw.level(this);
        web.getSettings().setBlockNetworkImage(l >= 3);
        web.evaluateJavascript(LQ_JS.replace("%Q%", l == 0 ? "" : LowBw.quality(l))
                .replace("%P%", l >= 3 ? "true" : "false")
                .replace("%B%", String.valueOf(LowBw.bufSecs(this))), null);
    }

    private boolean directOn() {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("mini_direct", false)
                && android.provider.Settings.canDrawOverlays(this);
    }

    private void applyDirect() {
        if (web != null) web.evaluateJavascript(DIRECT_JS.replace("%ON%", directOn() ? "true" : "false"), null);
    }

    /** يشغّل الفيديو (أو القائمة) في النافذة المصغّرة مباشرة دون مغادرة الصفحة الحالية. */
    private void playDirect(Uri u) {
        String id = u.getLastPathSegment();
        if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) return;
        String list = u.getQueryParameter("list");
        String url = "https://m.youtube.com/watch?v=" + id
                + (list != null && list.matches("[A-Za-z0-9_-]{10,64}") ? "&list=" + list : "");
        h.post(() -> {
            getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).edit().putBoolean("mini", true).apply();
            startBg(url, -1, false);
            say("\u062C\u0627\u0631\u064D \u0627\u0644\u062A\u0634\u063A\u064A\u0644 \u0641\u064A \u0627\u0644\u0646\u0627\u0641\u0630\u0629 \u0627\u0644\u0645\u0635\u063A\u0651\u0631\u0629");
        });
    }

    /** SponsorBlock: يتخطى المقاطع المحمّلة تلقائيًا (فحص كل 400ms داخل الصفحة). */
    private static final String SB_JS =
            "(function(id,segs){var w=window;w.__sbId=id;w.__sbSegs=segs;if(w.__sbInit)return;w.__sbInit=1;"
            + "setInterval(function(){try{var v=document.querySelector('video');"
            + "if(!v||!w.__sbSegs||!w.__sbId||location.href.indexOf(w.__sbId)<0)return;var t=v.currentTime;"
            + "for(var i=0;i<w.__sbSegs.length;i++){var s=w.__sbSegs[i];if(t>=s[0]&&t<s[1]-0.4){v.currentTime=s[1];break;}}}catch(e){}},400);})(%ID%,%SEGS%);";

    private String sbVid = null;       // الفيديو الذي حُمّلت له المقاطع
    private String sbSegs = "[]";
    private long lastBack = 0;
    private boolean okLongDone = false;

    private boolean sbOn() {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("sb_on", false);
    }

    /** يُستدعى كل ثانية: يجلب مقاطع الفيديو الحالي مرة واحدة، ثم يعيد حقنها دوريًا. */
    private void sbTick(int n) {
        if (web == null) return;
        if (!sbOn()) {
            if (!"[]".equals(sbSegs)) {
                sbSegs = "[]";
                web.evaluateJavascript("window.__sbSegs=[]", null);
            }
            sbVid = null;
            return;
        }
        final String v = curVid;
        if (v == null || !v.matches("[A-Za-z0-9_-]{6,20}")) return;
        if (!v.equals(sbVid)) {
            sbVid = v;
            sbSegs = "[]";
            final boolean extra = getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("sb_extra", false);
            Sponsor.fetch(v, extra, (id, segs) -> h.post(() -> {
                if (id.equals(sbVid)) {
                    sbSegs = segs;
                    sbInject();
                }
            }));
        } else if (n % 8 == 0) {
            sbInject();
        }
    }

    private void sbInject() {
        if (web == null || sbVid == null || "[]".equals(sbSegs)) return;
        web.evaluateJavascript(SB_JS.replace("%ID%", "'" + sbVid + "'").replace("%SEGS%", sbSegs), null);
    }

    // ---------- DeArrow / Return YouTube Dislike / تخطي الصمت / اختصارات الأرقام ----------
    private static final String DE_SCAN_JS =
            "(function(){var w=window;w.__deEls=w.__deEls||{};"
            + "var CARD='ytm-compact-video-renderer,ytm-video-with-context-renderer,yt-lockup-view-model,ytm-media-item,ytm-rich-item-renderer,ytm-playlist-video-renderer';"
            + "var as=document.querySelectorAll('a[href*=\"/watch?v=\"]');var ids=[];"
            + "for(var i=0;i<as.length&&ids.length<10;i++){var a=as[i];var c=a.closest(CARD);if(!c)continue;"
            + "var m=/[?&]v=([A-Za-z0-9_-]{11})/.exec(a.getAttribute('href')||'');if(!m)continue;"
            + "if(c.getAttribute('data-ytbg-de')===m[1])continue;c.setAttribute('data-ytbg-de',m[1]);"
            + "var l=(w.__deEls[m[1]]=w.__deEls[m[1]]||[]);if(l.indexOf(c)<0)l.push(c);if(ids.indexOf(m[1])<0)ids.push(m[1]);}"
            + "var cv=/[?&]v=([A-Za-z0-9_-]{11})/.exec(location.search);"
            + "if(cv&&location.pathname==='/watch'){if(w.__deMainSeen!==cv[1]){w.__deMainSeen=cv[1];w.__deMainId=cv[1];w.__deMainT='';if(ids.indexOf(cv[1])<0)ids.push(cv[1]);}"
            + "else if(w.__deMainT){var mt=document.querySelector('[class*=slim-video-information-title] .yt-core-attributed-string')||document.querySelector('[class*=slim-video-information-title]');if(mt&&mt.textContent!==w.__deMainT)mt.textContent=w.__deMainT;}}"
            + "return JSON.stringify(ids);})()";

    private static final String DE_APPLY_JS =
            "(function(id,d,th){var w=window;"
            + "var TS='[class*=media-item-headline],[class*=lockup-metadata-view-model-wiz__title],[class*=lockup-metadata-view-model-wiz__heading],[class*=lockup-metadata-view-model__title],ytm-compact-video-renderer h4,ytm-video-with-context-renderer h3,ytm-video-with-context-renderer h4';"
            + "var els=(w.__deEls&&w.__deEls[id])||[];"
            + "for(var i=0;i<els.length;i++){var c=els[i];if(c.getAttribute('data-ytbg-de')!==id)continue;"
            + "if(d.t){var t=c.querySelector(TS);if(t&&t.textContent!==d.t){if(!t.hasAttribute('data-ytbg-ot'))t.setAttribute('data-ytbg-ot',t.textContent);t.textContent=d.t;}}"
            + "if(th&&d.ts!==undefined){var im=c.querySelector('img');if(im){var u='https://dearrow-thumb.ajay.app/api/v1/getThumbnail?videoID='+id+'&time='+d.ts;"
            + "if(im.src!==u){im.referrerPolicy='no-referrer';im.setAttribute('data-ytbg-osrc',im.src);im.onerror=function(){this.onerror=null;this.src=this.getAttribute('data-ytbg-osrc');};im.src=u;}}}}"
            + "if(d.t&&w.__deMainId===id){w.__deMainT=d.t;var mt=document.querySelector('[class*=slim-video-information-title] .yt-core-attributed-string')||document.querySelector('[class*=slim-video-information-title]');if(mt&&mt.textContent!==d.t)mt.textContent=d.t;}"
            + "})(%ID%,%D%,%TH%);";

    private static final String RYD_JS =
            "(function(t){var bs=document.querySelectorAll('button[aria-label]');"
            + "var dis=/dislike|لم يعجبني|عدم الإعجاب|لا يعجبني/i;"
            + "for(var i=0;i<bs.length;i++){var a=bs[i].getAttribute('aria-label')||'';if(dis.test(a)){"
            + "var s=bs[i].querySelector('.__ytbgd');if(!s){s=document.createElement('span');s.className='__ytbgd';s.style.cssText='margin:0 6px;font-size:12px';bs[i].appendChild(s);}"
            + "s.textContent=t;return 'ok';}}return '';})('%T%')";

    /**
     * رسم صوتي واحد لعنصر الفيديو (createMediaElementSource مسموح مرة واحدة فقط لكل عنصر):
     *  - تخطي الصمت (يقيس الخرج النهائي).
     *  - عزل الكلام: دمج المركز (يُضعف الموسيقى/المؤثرات العريضة ستيريو) ← مرشّح 110–4200Hz ← رفع طفيف للوضوح ← ضاغط،
     *    وفي الوضع القوي «بوابة»: تُخفض الصوت إذا لم يكن في الإشارة إيقاع كلام (تذبذب الغلاف الزمني) لأكثر من ~1.2ث.
     * هذا فلترة إشارة وليس فصلًا بالذكاء الاصطناعي، فلا يزيل موسيقى مختلطة تحت صوت المتحدث بالكامل.
     */
    static final String AUDIO_JS =
            "(function(sil,fast,vc,mode){var w=window;w.__silOn=sil;w.__silFast=fast;w.__vcOn=vc;w.__vcMode=mode;\n"
            + "function note(s){try{if(w.top!==w)w.top.postMessage('ytbgA:'+s,'*');}catch(e){}}\n"
            + "if(w.__aInit)return;var v=document.querySelector('video');if(!v){note('novideo');return;}\n"
            + "if(!w.__aCtx){try{var C=w.AudioContext||w.webkitAudioContext;if(!C){note('noctx');return;}w.__aCtx=new C();}catch(e){note('err');return;}}\n"
            + "var ctx=w.__aCtx;\n"
            + "if(ctx.state!=='running'){try{ctx.resume();}catch(e){}note('suspended');return;}\n"
            + "if(v.__aTried)return;v.__aTried=1;\n"
            + "try{\n"
            + "var src=ctx.createMediaElementSource(v);\n"
            + "var dry=ctx.createGain(),wet=ctx.createGain(),out=ctx.createGain();dry.gain.value=1;wet.gain.value=0;\n"
            + "var mid=ctx.createGain();mid.channelCount=1;mid.channelCountMode='explicit';mid.channelInterpretation='speakers';\n"
            + "var hp=ctx.createBiquadFilter();hp.type='highpass';hp.frequency.value=110;hp.Q.value=0.7;\n"
            + "var lp=ctx.createBiquadFilter();lp.type='lowpass';lp.frequency.value=4200;lp.Q.value=0.7;\n"
            + "var pr=ctx.createBiquadFilter();pr.type='peaking';pr.frequency.value=2600;pr.Q.value=1;pr.gain.value=3;\n"
            + "var cp=ctx.createDynamicsCompressor();cp.threshold.value=-30;cp.knee.value=20;cp.ratio.value=4;cp.attack.value=0.005;cp.release.value=0.2;\n"
            + "var gate=ctx.createGain();gate.gain.value=1;var mk=ctx.createGain();mk.gain.value=1.25;\n"
            + "var anV=ctx.createAnalyser();anV.fftSize=1024;var anO=ctx.createAnalyser();anO.fftSize=1024;\n"
            + "src.connect(dry);dry.connect(out);\n"
            + "src.connect(mid);mid.connect(hp);hp.connect(lp);lp.connect(pr);pr.connect(cp);cp.connect(gate);gate.connect(mk);mk.connect(wet);wet.connect(out);\n"
            + "lp.connect(anV);out.connect(anO);anO.connect(ctx.destination);\n"
            + "w.__aInit=1;note('ok');var bufV=new Float32Array(anV.fftSize),bufO=new Float32Array(anO.fftSize);\n"
            + "var env=[],quiet=0,fastNow=false,saved=1,noV=0,lastVc=-1,lastGate=1;\n"
            + "function rms(an,b){an.getFloatTimeDomainData(b);var s=0;for(var i=0;i<b.length;i++)s+=b[i]*b[i];return Math.sqrt(s/b.length);}\n"
            + "var iv=setInterval(function(){try{\n"
            + "if(document.querySelector('video')!==v){clearInterval(iv);w.__aInit=0;return;}\n"
            + "var t=ctx.currentTime,on=!!w.__vcOn;\n"
            + "if(on!==lastVc){lastVc=on;wet.gain.setTargetAtTime(on?1:0,t,0.05);dry.gain.setTargetAtTime(on?0:1,t,0.05);}\n"
            + "var g=1;\n"
            + "if(on&&w.__vcMode===1&&!v.paused){var r=rms(anV,bufV);env.push(r);if(env.length>25)env.shift();\n"
            + "var m=0,i;for(i=0;i<env.length;i++)m+=env[i];m/=env.length;var sd=0;for(i=0;i<env.length;i++)sd+=(env[i]-m)*(env[i]-m);sd=Math.sqrt(sd/env.length);\n"
            + "var speech=m>0.004&&(sd/m)>0.45;\n"
            + "if(speech||env.length<10){noV=0;}else{noV+=60;}\n"
            + "if(noV>=1200)g=0.08;}\n"
            + "else{env.length=0;noV=0;}\n"
            + "if(g!==lastGate){lastGate=g;gate.gain.setTargetAtTime(g,t,g===1?0.03:0.25);}\n"
            + "var s=rms(anO,bufO);var silent=s<0.006&&!v.paused;\n"
            + "if(!w.__silOn){if(fastNow){v.playbackRate=saved;fastNow=false;}quiet=0;return;}\n"
            + "if(silent){quiet+=60;if(quiet>=500&&!fastNow){saved=v.playbackRate;v.playbackRate=w.__silFast;fastNow=true;}}\n"
            + "else{quiet=0;if(fastNow){v.playbackRate=saved;fastNow=false;}}\n"
            + "}catch(e){}},60);\n"
            + "}catch(e){v.__aTried=0;note('err');}})(%SIL%,%FAST%,%VC%,%MODE%);";

    private static final float[] SIL_SPEEDS = {2f, 2.5f, 3f, 4f};

    private boolean prefD(String k, boolean def) {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean(k, def);
    }

    private boolean prefB(String k) {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean(k, false);
    }

    private boolean deBusy = false;

    private void deTick(int n) {
        if (web == null || !prefB("de_on") || n % 3 != 0 || deBusy) return;
        deBusy = true;
        web.evaluateJavascript(DE_SCAN_JS, val -> {
            deBusy = false;
            try {
                if (val == null || val.equals("null")) return;
                Object o = new org.json.JSONTokener(val).nextValue();
                if (!(o instanceof String)) return;
                org.json.JSONArray arr = new org.json.JSONArray((String) o);
                final boolean th = prefB("de_thumb");
                for (int i = 0; i < arr.length(); i++) {
                    String id = arr.getString(i);
                    if (!id.matches("[A-Za-z0-9_-]{11}")) continue;
                    Sponsor.branding(id, th, (vid, json) -> h.post(() -> {
                        if (web == null || json == null || json.equals("{}")) return;
                        web.evaluateJavascript(DE_APPLY_JS.replace("%ID%", "'" + vid + "'")
                                .replace("%D%", json).replace("%TH%", th ? "1" : "0"), null);
                    }));
                }
            } catch (Throwable ignored) { }
        });
    }

    private String rydVid = null, rydTxt = "";
    private int rydMiss = 0;

    private void rydTick(int n) {
        if (web == null) return;
        if (!prefB("ryd_on")) {
            rydVid = null;
            return;
        }
        final String v = curVid;
        if (v == null || !v.matches("[A-Za-z0-9_-]{11}")) return;
        if (!v.equals(rydVid)) {
            rydVid = v;
            rydTxt = "";
            rydMiss = 0;
            Sponsor.dislikes(v, (id, t) -> h.post(() -> {
                if (id.equals(rydVid)) {
                    rydTxt = t;
                    rydInject();
                }
            }));
        } else if (n % 4 == 0) {
            rydInject();
        }
    }

    private void rydInject() {
        final String t = rydTxt;
        if (web == null || t.isEmpty() || !t.matches("[0-9.KMB]+")) return;
        web.evaluateJavascript(RYD_JS.replace("%T%", t), val -> {
            if (val != null && val.contains("ok")) {
                rydMiss = -1000;
            } else if (++rydMiss == 3) {
                say("\uD83D\uDC4E " + t);   // لم نجد زر عدم الإعجاب: نعرض الرقم مرة واحدة
            }
        });
    }

    private boolean silWas = false;

    private void silTick(int n) {
        if (web == null) return;
        boolean sil = prefB("sil_on");
        boolean vc = prefB("voice_on");
        if (!sil && !vc) {
            if (silWas) {
                silWas = false;
                web.evaluateJavascript("window.__silOn=0;window.__vcOn=0", null);
            }
            return;
        }
        if (curVid == null || n % 8 != 0) return;
        silWas = true;
        android.content.SharedPreferences sp0 = getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE);
        int idx = sp0.getInt("sil_speed", 1);
        float sp = SIL_SPEEDS[Math.max(0, Math.min(SIL_SPEEDS.length - 1, idx))];
        int mode = Math.max(0, Math.min(1, sp0.getInt("voice_mode", 0)));
        web.evaluateJavascript(AUDIO_JS.replace("%SIL%", sil ? "1" : "0")
                .replace("%FAST%", String.valueOf(sp))
                .replace("%VC%", vc ? "1" : "0")
                .replace("%MODE%", String.valueOf(mode)), null);
    }

    /** يقفز إلى n×10% من مدة الفيديو. */
    private void seekPct(final int n) {
        web.evaluateJavascript("(function(p){var v=document.querySelector('video');if(!v||!(v.duration>0))return '';"
                + "v.currentTime=v.duration*p/10;return 'ok';})(" + n + ")",
                val -> say("\u23E9 " + (n * 10) + "%"));
    }

    /** تنقل الريموت داخل صفحة يوتيوب (إطار تحديد + تنقل مكاني). %RING% لون الإطار. */
    private static final String TV_JS =
            "(function(){var w=window;\n"
            + "var st=document.getElementById('__ytbgtv');\n"
            + "if(!st){st=document.createElement('style');st.id='__ytbgtv';(document.head||document.documentElement).appendChild(st);}\n"
            + "st.textContent='.__tvf{outline:%W%px solid %RING% !important;outline-offset:-2px !important;border-radius:10px !important;box-shadow:0 0 0 6px rgba(255,255,255,.25) !important}';\n"
            + "if(!w.__tvInit){w.__tvInit=1;\n"
            + "var SEL=\"video,a[href],button,[role=button],[role=tab],[role=link],input,select,textarea,[tabindex]:not([tabindex='-1'])\";\n"
            + "var cur=null;\n"
            + "function vis(e){var r=e.getBoundingClientRect();if(r.width<10||r.height<10)return false;\n"
            + " if(r.bottom<0||r.top>innerHeight||r.right<0||r.left>innerWidth)return false;\n"
            + " var cs=getComputedStyle(e);return cs.visibility!=='hidden'&&cs.display!=='none'&&cs.opacity!=='0'&&!e.disabled;}\n"
            + "function list(){var a=document.querySelectorAll(SEL),o=[],seen={};for(var i=0;i<a.length;i++){if(vis(a[i])){var h=a[i].tagName==='A'?a[i].href:'';if(h&&seen[h])continue;if(h)seen[h]=1;o.push(a[i]);}}return o;}\n"
            + "function mark(e){if(cur)cur.classList.remove('__tvf');cur=e;\n"
            + " if(e){e.classList.add('__tvf');try{e.focus({preventScroll:true});}catch(x){}\n"
            + "  var r=e.getBoundingClientRect();if(r.top<80||r.bottom>innerHeight-60){e.scrollIntoView({block:'center',inline:'nearest'});}}}\n"
            + "w.__tvNav=function(d){\n"
            + " var ae=document.activeElement;\n"
            + " if(ae&&/^(INPUT|TEXTAREA)$/.test(ae.tagName)&&(d==='left'||d==='right')){\n"
            + "  try{var p=ae.selectionStart;p+=(d==='left'?-1:1);p=Math.max(0,Math.min(ae.value.length,p));ae.setSelectionRange(p,p);}catch(x){}\n"
            + "  return 'caret';}\n"
            + "if(cur&&cur.tagName==='VIDEO'&&document.contains(cur)){if(d==='ok'){cur.paused?cur.play():cur.pause();return 'vid';}if(d==='left'||d==='right'){cur.currentTime=Math.max(0,cur.currentTime+(d==='right'?10:-10));return 'seek';}}\n"
            + "if(d==='ok'){if(cur&&document.contains(cur)){cur.click();return 'click';}return 'none';}\n"
            + " var all=list();if(!all.length)return 'none';\n"
            + " var i,r,best=null,bd=1e12;\n"
            + " if(!cur||!document.contains(cur)||(!w.__tvH&&!vis(cur))){\n"
            + "  for(i=0;i<all.length;i++){r=all[i].getBoundingClientRect();var dd=r.top*2+Math.abs(r.left+r.width/2-innerWidth/2);if(dd<bd){bd=dd;best=all[i];}}\n"
            + "  mark(best);return 'init';}\n"
            + " var c=cur.getBoundingClientRect(),cx=c.left+c.width/2,cy=c.top+c.height/2,bs=1e12;\n"
            + " for(i=0;i<all.length;i++){var e=all[i];if(e===cur||cur.contains(e)||e.contains(cur))continue;\n"
            + "  r=e.getBoundingClientRect();var x=r.left+r.width/2,y=r.top+r.height/2,dx=x-cx,dy=y-cy,pri,sec;\n"
            + "  if(d==='right'){if(dx<=4)continue;if(Math.abs(dy)>Math.max(c.height,r.height)*0.8)continue;pri=dx;sec=Math.abs(dy);}\n"
            + "  else if(d==='left'){if(dx>=-4)continue;if(Math.abs(dy)>Math.max(c.height,r.height)*0.8)continue;pri=-dx;sec=Math.abs(dy);}\n"
            + "  else if(d==='down'){if(dy<=4)continue;pri=dy;sec=Math.abs(dx);}\n"
            + "  else{if(dy>=-4)continue;pri=-dy;sec=Math.abs(dx);}\n"
            + "  var s=pri+sec*2.2;if(s<bs){bs=s;best=e;}}\n"
            + " if(best){mark(best);return 'moved';}\n"
            + "if((d==='left'||d==='right')&&!w.__tvH){var p=cur.parentElement;while(p&&p!==document.body){if(p.scrollWidth>p.clientWidth+8&&/(auto|scroll)/.test(getComputedStyle(p).overflowX)){var x0=p.scrollLeft;p.scrollBy(d==='right'?p.clientWidth*0.7:-p.clientWidth*0.7,0);if(Math.abs(p.scrollLeft-x0)>2){w.__tvH=1;var rr=w.__tvNav(d);w.__tvH=0;if(rr==='moved')return rr;p.scrollLeft=x0;return 'edge';}}p=p.parentElement;}}\n"
            + " if(d==='down'||d==='up'){var y0=scrollY;scrollBy(0,d==='down'?innerHeight*0.7:-innerHeight*0.7);\n"
            + "  if(Math.abs(scrollY-y0)<2)return d==='up'?'edge-up':'edge';return 'scrolled';}\n"
            + " return 'edge';};\n"
            + "}\n"
            + "})();\n";

    private static final String[] TV_RINGS = {"#ffeb3b", "#69f0ae", "#18ffff", "#ffffff"};

    private View topBarView = null;
    private RemoteServer rs = null;

    private String tvRing() {
        int i = getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getInt("tv_ring", 0);
        return TV_RINGS[Math.max(0, Math.min(TV_RINGS.length - 1, i))];
    }

    /** d من قائمة ثابتة فقط: up/down/left/right/ok. */
    private void tvNav(final String d) {
        if (web == null) return;
        web.evaluateJavascript(TV_JS.replace("%RING%", tvRing()).replace("%W%", prefB("tv_big") ? "9" : "4") + ";window.__tvNav('" + d + "')", val -> {
            if (val != null && val.contains("edge-up")) focusTopBar();
        });
    }

    private void focusTopBar() {
        if (topBarView instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) topBarView;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c.getVisibility() == View.VISIBLE) {
                    c.setFocusable(true);
                    if (c.requestFocus()) return;
                }
            }
        }
    }

    /** يكتب نصًا في حقل البحث/الإدخال المحدد (النص يُمرَّر كسلسلة JSON آمنة). */
    private void tvType(String t) {
        if (web == null || t == null || t.isEmpty()) return;
        web.evaluateJavascript("(function(t){var e=document.activeElement;"
                + "if(!e||!/^(INPUT|TEXTAREA)$/.test(e.tagName)){var q=document.querySelector('input[type=search],input[name=search_query],input[type=text]');if(q){q.focus();e=q;}}"
                + "if(!e)return '';var p=Object.getOwnPropertyDescriptor(e.tagName==='INPUT'?HTMLInputElement.prototype:HTMLTextAreaElement.prototype,'value');"
                + "p.set.call(e,(e.value||'')+t);e.dispatchEvent(new Event('input',{bubbles:true}));return 'ok';})("
                + org.json.JSONObject.quote(t) + ")", null);
    }

    private void tvEnter() {
        if (web == null) return;
        web.evaluateJavascript("(function(){var e=document.activeElement;if(!e)return;"
                + "var o={key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true};"
                + "e.dispatchEvent(new KeyboardEvent('keydown',o));e.dispatchEvent(new KeyboardEvent('keypress',o));e.dispatchEvent(new KeyboardEvent('keyup',o));"
                + "var f=e.form;if(f&&f.requestSubmit){try{f.requestSubmit();}catch(x){}}})()", null);
    }

    // ---------- ريموت الهاتف (RemoteServer) ----------
    private void rcTick() {
        boolean on = prefB("rc_on");
        if (rs != null && rs.isStopped()) {
            rs = null;
            if (on) {
                getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).edit().putBoolean("rc_on", false).apply();
                say("أُوقف ريموت الهاتف (انتهت المدة أو أُغلق)");
            }
            on = prefB("rc_on");
        }
        if (on && rs == null) {
            try {
                java.io.InputStream in = getAssets().open("remote.html");
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                rs = RemoteServer.start(bo.toByteArray(), (c, t) -> h.post(() -> rcExec(c, t)));
                showPairDialog();
            } catch (Throwable e) {
                getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).edit().putBoolean("rc_on", false).apply();
                say("تعذّر تشغيل الريموت: اتصل بشبكة Wi-Fi أولًا");
            }
        } else if (!on && rs != null) {
            rs.stop();
            rs = null;
        }
        if (rs != null && rs.takeLockAlert()) say("حُجب الريموت 5 دقائق بعد محاولات رمز خاطئة");
    }

    private void showPairDialog() {
        final RemoteServer r = rs;
        if (r == null) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("ريموت الهاتف")
                .setMessage("افتح هذا الرابط في متصفح هاتفك (على نفس شبكة Wi-Fi):\n\n" + r.url()
                        + "\n\nرمز الاقتران:\n" + r.code()
                        + "\n\nالرمز لا يُرسَل عبر الشبكة ويتجدد عند كل تشغيل. يتوقف الريموت وحده بعد 15 دقيقة بلا استخدام، ويُقفل 5 دقائق بعد 5 محاولات خاطئة. الاتصال غير مشفّر فاستعمله على شبكة منزلك فقط.")
                .setPositiveButton("إغلاق", null)
                .setNegativeButton("إيقاف الريموت", (dlg, which) -> {
                    getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).edit().putBoolean("rc_on", false).apply();
                    if (rs != null) {
                        rs.stop();
                        rs = null;
                    }
                }).show();
    }

    /** ينفّذ أمرًا وصل من الهاتف (على خيط الواجهة). الأوامر من قائمة ثابتة تحققها RemoteServer. */
    private void rcExec(String c, String t) {
        if (web == null) return;
        boolean fs = fsView != null;
        switch (c) {
            case "up": case "down": case "left": case "right":
                if (fs && (c.equals("left") || c.equals("right"))) onRemote(c.equals("right") ? RemoteControl.FWD : RemoteControl.REW);
                else if (fs) onRemote(c.equals("up") ? RemoteControl.VOL_UP : RemoteControl.VOL_DOWN);
                else tvNav(c);
                break;
            case "ok": if (fs) onRemote(RemoteControl.PLAY_PAUSE); else tvNav("ok"); break;
            case "back": onBackPressed(); break;
            case "home": web.loadUrl(HOME); break;
            case "play": onRemote(RemoteControl.PLAY_PAUSE); break;
            case "next": onRemote(RemoteControl.NEXT); break;
            case "prev": onRemote(RemoteControl.PREV); break;
            case "fwd": onRemote(RemoteControl.FWD); break;
            case "rew": onRemote(RemoteControl.REW); break;
            case "volup": onRemote(RemoteControl.VOL_UP); break;
            case "voldown": onRemote(RemoteControl.VOL_DOWN); break;
            case "speedup": onRemote(RemoteControl.SPEED_UP); break;
            case "speeddown": onRemote(RemoteControl.SPEED_DOWN); break;
            case "like": onRemote(RemoteControl.LIKE); break;
            case "dislike": onRemote(RemoteControl.DISLIKE); break;
            case "text": tvType(t); break;
            case "enter": tvEnter(); break;
            default: break;
        }
    }

    /** يحقن ملف الخط المخصص (base64) كخط ytbgcf داخل صفحة يوتيوب. */
    private static final String FONT_JS =
            "(function(){var d='%D%';var k=d.length+d.substring(0,40);if(window.__ytbgFk===k)return;"
            + "try{var b=atob(d),u=new Uint8Array(b.length);for(var i=0;i<b.length;i++)u[i]=b.charCodeAt(i);"
            + "var ff=new FontFace('ytbgcf',u.buffer);"
            + "ff.load().then(function(f){document.fonts.add(f);window.__ytbgFk=k;}).catch(function(){});}catch(e){}})();";

    private int titlePct() {
        return FontPrefs.titlePct(this);
    }

    private void applyTitle() {
        if (web == null) return;
        try {
            int z = FontPrefs.pagePct(this);
            if (web.getSettings().getTextZoom() != z) web.getSettings().setTextZoom(z);
        } catch (Throwable ignored) { }
        int p = titlePct();
        String l = "";
        String w = p == 100 ? "" : String.format(java.util.Locale.US, "%.1f", 18f * p / 100f);
        String f = FontPrefs.cssFamily(this);
        String b = FontPrefs.bold(this) ? "700" : "";
        if (f.equals("ytbgcf")) {
            String d = FontPrefs.base64(this);
            if (d != null) web.evaluateJavascript(FONT_JS.replace("%D%", d), null);
            else f = "";
        }
        web.evaluateJavascript(CAP_JS.replace("%P%", String.valueOf(FontPrefs.capPct(this)))
                .replace("%C%", FontPrefs.capColor(this)).replace("%B%", FontPrefs.capBg(this)), null);
        applyNoAutoCc();
        applyDirect();
        applyLowBw();
        web.evaluateJavascript(SCALE_JS.replace("%T%", String.valueOf(p)).replace("%M%", String.valueOf(FontPrefs.metaPct(this))), null);
        web.evaluateJavascript(TITLE_JS.replace("%L%", l).replace("%W%", w).replace("%F%", f).replace("%B%", b), null);
    }

    private boolean hideSubs() {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("hide_subs", true);
    }

    private void applySubs() {
        if (web != null) web.evaluateJavascript(SUBS_JS.replace("%ON%", hideSubs() ? "1" : "0"), null);
    }

    /** هل يوجد حساب مسجَّل الدخول؟ (كوكيز الجلسة). بدونه يبقى تبويب «أنت» ظاهرًا لأنه طريق تسجيل الدخول. */
    private boolean signedIn() {
        try {
            CookieManager c = CookieManager.getInstance();
            String ck = c.getCookie("https://m.youtube.com");
            if (ck == null) ck = c.getCookie("https://www.youtube.com");
            return ck != null && (ck.contains("SAPISID=") || ck.contains("LOGIN_INFO=")
                    || ck.contains("__Secure-3PAPISID="));
        } catch (Exception e) {
            return false;
        }
    }

    private boolean hideYou() {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("hide_you", true)
                && signedIn();
    }

    private void applyYou() {
        if (web != null) web.evaluateJavascript(YOU_JS.replace("%ON%", hideYou() ? "1" : "0"), null);
    }

    private TextView headBtn;
    private int pageT = -1;               // آخر موضع معروف لفيديو الصفحة (ثانية)
    private boolean pagePlaying = false;  // هل فيديو الصفحة يعمل الآن؟
    private String lastLogged = null;     // آخر فيديو سُجّل في السجل
    private String curVid = null;          // فيديو الصفحة الحالي
    private int savedT = -1;               // آخر موضع حُفظ لهذا الفيديو
    private boolean internalNav = false;  // انتقال داخلي (الإعدادات) لا يُعدّ مغادرة للتطبيق

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            boolean act = PlayerService.active;
            boolean hideBar = getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("hide_bar", true);
            strip.setVisibility(act && !hideBar ? View.VISIBLE : View.GONE);
            if (act) {
                stripTitle.setText(PlayerService.title);
                stripToggle.setText(PlayerService.playingNow ? "\u275A\u275A" : "\u25B6");
            }
            int dSec = PlayerService.dur / 1000;
            boolean showSeek = act && dSec > 0 && !hideBar;
            seekRow.setVisibility(showSeek ? View.VISIBLE : View.GONE);
            if (showSeek && !seekDrag) {
                seekBar.setMax(dSec);
                seekBar.setProgress(Math.min(dSec, PlayerService.pos / 1000));
                seekCur.setText(PlayerService.fmt(PlayerService.pos));
                seekTot.setText(PlayerService.fmt(PlayerService.dur));
            }
            updatePage();
            ensureRemote();
            ensureVoice();
            if (++youTick % 3 == 0) applyYou();
            sbTick(youTick);
            rydTick(youTick);
            deTick(youTick);
            silTick(youTick);
            if (youTick % 2 == 0) rcTick();
            if (youTick % 8 == 0 && (FontPrefs.mode(BrowserActivity.this) != 0 || FontPrefs.bold(BrowserActivity.this)
                    || FontPrefs.titlePct(BrowserActivity.this) != 100
                    || FontPrefs.metaPct(BrowserActivity.this) != 100
                    || FontPrefs.pagePct(BrowserActivity.this) != 100
                    || FontPrefs.capActive(BrowserActivity.this))) applyTitle();
            h.postDelayed(this, perfMode() ? 3000 : 1000);
        }
    };

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView label(String t, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp * FontPrefs.uiScale(this));
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setTypeface(FontPrefs.face(this, bold));
        return v;
    }

    private TextView iconBtn(String t, int color, View.OnClickListener l) {
        TextView v = label(t, 22, color, false);
        v.setTextSize(22);   // الأزرار والأيقونات لا تتأثر بمقياس الخط
        v.setGravity(Gravity.CENTER);
        v.setClickable(true);
        v.setOnClickListener(l);
        return v;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Compat.routeBack(this);
        Guard.applySecure(this);
        Compat.publishShareShortcut(this);
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        final int bar = dark ? 0xFF212121 : 0xFFFFFFFF;
        final int fg = dark ? 0xFFF1F1F1 : 0xFF0F0F0F;
        final int sub = dark ? 0xFFAAAAAA : 0xFF606060;
        final int red = 0xFFE5384D;
        savedWebState = b;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(bar);

        // ===== الشريط العلوي =====
        LinearLayout top = new LinearLayout(this);
        topBarView = top;
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(bar);
        top.setPadding(dp(14), 0, dp(6), 0);
        top.addView(iconBtn("\u2630", fg, v -> openLibrary(1)), new LinearLayout.LayoutParams(dp(44), dp(48)));
        TextView logo = label(getString(R.string.app_title), 18, red, true);
        top.addView(logo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        top.addView(iconBtn("\u2302", fg, v -> web.loadUrl(HOME)), new LinearLayout.LayoutParams(dp(44), dp(48)));
        // ☆ = اشتراك محلي مباشر (ضغطة مطوّلة: قائمة كاملة) ، ☰ = المكتبة (الاشتراكات والسجل) مباشرة
        View starBtn = iconBtn("\u2606", fg, v -> subscribeHere());
        starBtn.setOnLongClickListener(v -> {
            showLibraryMenu();
            return true;
        });
        top.addView(starBtn, new LinearLayout.LayoutParams(dp(44), dp(48)));
        headBtn = iconBtn("\uD83C\uDFA7", fg, v -> playBackground());
        headBtn.setAlpha(0.35f);
        top.addView(headBtn, new LinearLayout.LayoutParams(dp(44), dp(48)));
        top.addView(iconBtn("\u2B07", fg, v -> openInYoutubeApp()), new LinearLayout.LayoutParams(dp(44), dp(48)));
        micTop = iconBtn("\uD83C\uDF99", fg, v -> toggleTopMic());
        micTop.setVisibility(micFromLaunch() ? View.VISIBLE : View.GONE);
        top.addView(micTop, new LinearLayout.LayoutParams(dp(44), dp(48)));
        top.addView(iconBtn("\u2699", fg, v -> openSettings()),
                new LinearLayout.LayoutParams(dp(44), dp(48)));
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        // ===== صفحة يوتيوب =====
        holder = new FrameLayout(this);
        root.addView(holder, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ===== شريط التشغيل الحالي (يظهر فقط أثناء التشغيل في الخلفية) =====
        strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setBackgroundColor(dark ? 0xFF303030 : 0xFFF2F2F2);
        strip.setPadding(dp(14), 0, dp(6), 0);
        strip.setVisibility(View.GONE);
        stripTitle = label("", 13, fg, false);
        stripTitle.setSingleLine(true);
        stripTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        stripTitle.setClickable(true);
        stripTitle.setOnClickListener(v -> openSettings());
        strip.addView(stripTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        stripToggle = iconBtn("\u25B6", fg, v -> startService(
                new Intent(this, PlayerService.class).setAction(PlayerService.A_TOGGLE)));
        strip.addView(stripToggle, new LinearLayout.LayoutParams(dp(44), dp(44)));
        strip.addView(iconBtn("\u2715", sub, v -> startService(
                new Intent(this, PlayerService.class).setAction(PlayerService.A_STOP))),
                new LinearLayout.LayoutParams(dp(44), dp(44)));
        root.addView(strip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        // ===== شريط سحب الموضع تحت شريط التشغيل =====
        seekRow = new LinearLayout(this);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        seekRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        seekRow.setBackgroundColor(dark ? 0xFF303030 : 0xFFF2F2F2);
        seekRow.setPadding(dp(14), 0, dp(14), dp(4));
        seekRow.setVisibility(View.GONE);
        seekCur = label("0:00", 12, sub, false);
        seekTot = label("0:00", 12, sub, false);
        seekBar = new android.widget.SeekBar(this);
        seekBar.setMax(1);
        seekBar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar sb, int p, boolean fromUser) {
                if (fromUser) seekCur.setText(PlayerService.fmt(p * 1000));
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar sb) {
                seekDrag = true;
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar sb) {
                seekDrag = false;
                if (PlayerService.active) {
                    startService(new Intent(BrowserActivity.this, PlayerService.class)
                            .setAction(PlayerService.A_SEEK)
                            .putExtra(PlayerService.EXTRA_START, sb.getProgress()));
                }
            }
        });
        seekRow.addView(seekCur, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        seekRow.addView(seekBar, new LinearLayout.LayoutParams(0, dp(32), 1f));
        seekRow.addView(seekTot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(seekRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        lastHide = hideShorts();
        lastPerf = perfMode();
        String iu = intentUrl(getIntent());
        createWeb(b == null ? (iu != null ? iu : HOME) : null);
    }

    private void createWeb(String startUrl) {
        exitFullscreen();
        holder.removeAllViews();
        web = new WebView(this);
        WebSettings s = web.getSettings();
        if (defUa == null) defUa = s.getUserAgentString();
        lastMobile = mobileUa();
        uaSign = false;
        s.setUserAgentString(lastMobile ? toMobile(defUa) : defUa);
        s.setJavaScriptEnabled(true); // مطلوب لموقع يوتيوب
        s.setDomStorageEnabled(true);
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
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true); // مطلوب لتسجيل الدخول إلى حساب يوتيوب

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int p) {
                progress.setProgress(p);
                progress.setVisibility(p < 100 ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback cb) {
                enterFullscreen(view, cb);
            }

            @Override
            public void onHideCustomView() {
                exitFullscreen();
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture,
                                          android.os.Message resultMsg) {
                return false;
            }

            @Override
            public void onPermissionRequest(android.webkit.PermissionRequest request) {
                request.deny();
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin,
                                                           android.webkit.GeolocationPermissions.Callback cb) {
                cb.invoke(origin, false, false);
            }
        });
        web.setDownloadListener((url, ua, cd, mime, len) ->
                Toast.makeText(this, "\u0627\u0644\u062A\u0646\u0632\u064A\u0644\u0627\u062A \u0645\u0639\u0637\u0644\u0629 \u0644\u0623\u0633\u0628\u0627\u0628 \u0623\u0645\u0646\u064A\u0629", Toast.LENGTH_SHORT).show());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (r == null || r.getUrl() == null) return true;
                Uri u = r.getUrl();
                // تشغيل مباشر في النافذة المصغّرة (رابط داخلي خاص بالتطبيق من سكربت الصفحة)
                if ("ytbgplay".equals(u.getScheme())) {
                    if (directOn()) playDirect(u);
                    return true;
                }
                // تحميل كامل لصفحة فيديو (ليس SPA): يُحوَّل أيضًا للنافذة المصغّرة
                if (r.isForMainFrame() && r.hasGesture() && directOn() && PlayerService.navAllowedBrowser(u)
                        && PlayerService.parseVideoId(u.toString()) != null) {
                    playDirect(Uri.parse("ytbgplay://play/" + PlayerService.parseVideoId(u.toString())
                            + (PlayerService.parseListId(u.toString()) != null ? "?list=" + PlayerService.parseListId(u.toString()) : "")));
                    return true;
                }
                // نسمح فقط بالتنقل داخل نطاقات يوتيوب/جوجل المعروفة؛ أي رابط آخر يُحجب
                if (r.isForMainFrame() && PlayerService.navAllowedBrowser(u)) {
                    String hh = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.US);
                    setSignUa(v, hh.startsWith("accounts.google.") || hh.equals("accounts.youtube.com")
                            || hh.equals("myaccount.google.com"));
                }
                return r.isForMainFrame() && !PlayerService.navAllowedBrowser(u);
            }

            /** الوضع الصارم: يحجب أي طلب (صور/سكربت/اتصال) خارج نطاقات يوتيوب وجوجل أو غير HTTPS. */
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                try {
                    if (r == null || r.getUrl() == null || !prefB("strict_net")) return null;
                    Uri u = r.getUrl();
                    String sc = u.getScheme() == null ? "" : u.getScheme().toLowerCase(java.util.Locale.US);
                    if (sc.equals("data") || sc.equals("blob") || sc.equals("about")) return null;
                    if (!sc.equals("https") || !Guard.strictHostAllowed(u.getHost())) {
                        return new android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Blocked",
                                new java.util.HashMap<String, String>(), new java.io.ByteArrayInputStream(new byte[0]));
                    }
                } catch (Throwable ignored) { }
                return null;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                applyHide();
            }

            @Override
            public void doUpdateVisitedHistory(WebView v, String url, boolean isReload) {
                applyHide();
                checkShorts(url);
                trackVideo(url);
            }

            @Override
            public void onReceivedSslError(WebView v, android.webkit.SslErrorHandler handler,
                                           android.net.http.SslError error) {
                handler.cancel();
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                h.post(() -> createWeb(HOME));
                return true;
            }
        });
        holder.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        if (startUrl != null) {
            web.loadUrl(startUrl);
        } else if (savedWebState != null) {
            if (web.restoreState(savedWebState) == null) web.loadUrl(HOME);
        } else {
            web.loadUrl(HOME);
        }
    }

    /** على التابلت يعرض يوتيوب نسخة الحاسوب الثقيلة؛ نفرض نسخة الجوال الأخف. */
    private boolean mobileUa() {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("mobile_ua", true);
    }

    private boolean uaSign = false;

    /** جوجل ترفض تسجيل الدخول من WebView المعلَن، فنُزيل «wv» من الوكيل في صفحات الدخول فقط ونعيده بعدها (حتى لا يتغيّر سلوك مشغّل يوتيوب). */
    private void setSignUa(WebView v, boolean sign) {
        if (v == null || sign == uaSign) return;
        uaSign = sign;
        String base = lastMobile ? toMobile(defUa) : defUa;
        v.getSettings().setUserAgentString(sign && base != null
                ? base.replace("; wv)", ")").replaceAll(" Version/\\d+(\\.\\d+)*", "") : base);
    }

    private static String toMobile(String ua) {
        if (ua == null) return ua;
        if (ua.contains(" Mobile")) return ua;
        return ua.replace("Safari/", "Mobile Safari/");
    }

    /** يعرض فيديو يوتيوب بملء الشاشة فوق كل الواجهة (زر التوسيع داخل المشغّل). */
    // ---------- زر سريع لفتح/إغلاق الميكروفون (التحكم الصوتي) في ملء الشاشة ----------
    private TextView micBtn;

    private void addMicButton() {
        if (fsBox == null) return;
        micBtn = iconBtn("", Color.WHITE, v -> setMic(!voiceOn()));
        micBtn.setTextSize(20);
        micBtn.setAlpha(0.55f);
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(dp(44), dp(44),
                Gravity.START | Gravity.CENTER_VERTICAL);   // منتصف الحافة: بعيد عن أزرار مشغّل يوتيوب
        ml.setMarginStart(dp(10));
        fsBox.addView(micBtn, ml);
        updateMicBtn();
    }

    private void updateMicBtn() {
        if (micBtn == null) return;
        boolean on = voiceOn();
        micBtn.setText(on ? "\uD83C\uDF99" : "\uD83D\uDD07");
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(on ? 0xCC2E7D32 : 0xCC555555);   // أخضر = الميكروفون مفتوح، رمادي = مغلق
        micBtn.setBackground(g);
    }

    /** يفتح/يغلق الميكروفون (نفس سويتش الإعدادات) فورًا دون دخول الإعدادات. */
    private void setMic(boolean on) {
        sp().edit().putBoolean("voice_ctl", on).apply();
        if (!on && voice != null) voice.stop();
        if (on) { voiceAsked = false; micSessionOff = false; }
        ensureVoice();
        updateMicBtn();
        updateTopMic();
        toast(on ? "تم فتح الميكروفون (التحكم الصوتي)" : "تم إغلاق الميكروفون (التحكم الصوتي متوقف)");
    }

    private void enterFullscreen(View view, WebChromeClient.CustomViewCallback cb) {
        if (fsView != null) {
            if (cb != null) cb.onCustomViewHidden();
            return;
        }
        fsView = view;
        fsCb = cb;
        pendingFsId = null;
        fsBox = new VolumeLayout(this);
        fsBox.setBackgroundColor(Color.BLACK);
        fsBox.addView(view, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        ((ViewGroup) getWindow().getDecorView()).addView(fsBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addMicButton();
        fsBox.setKeepScreenOn(true);
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        setSystemBars(false);
        if (Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                    ? android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        if (fsFill() && !pseudoFs) {
            h.postDelayed(fsFillTick, 300);
        }
    }

    private boolean fsFill() {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("fs_fill", false);
    }

    private final Runnable fsFillTick = new Runnable() {
        @Override
        public void run() {
            if (fsView == null || web == null) return;
            web.evaluateJavascript(PSEUDO_JS.replace("%M%", "2").replace("%P%", "0"), null);
            h.postDelayed(this, 1500);
        }
    };

    /** إيماءة السحب العمودي بإصبع واحد لرفع/خفض الصوت أثناء ملء الشاشة (النقرات العادية تمرّ للمشغّل). */
    private class VolumeLayout extends FrameLayout {
        private final android.media.AudioManager am =
                (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        private final int slop = android.view.ViewConfiguration.get(BrowserActivity.this).getScaledTouchSlop();
        private TextView hud;
        private float downX, downY;
        private int startVol, maxVol;
        private boolean dragging, bright, horiz;
        private float startBr;
        private final Runnable hideHud = () -> hud.setVisibility(View.GONE);

        VolumeLayout(android.content.Context c) {
            super(c);
            hud = new TextView(c);
            hud.setTextColor(Color.WHITE);
            hud.setTextSize(20);
            hud.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            hud.setGravity(Gravity.CENTER);
            hud.setPadding(dp(18), dp(10), dp(18), dp(10));
            GradientDrawable g = new GradientDrawable();
            g.setColor(0xB3000000);
            g.setCornerRadius(dp(24));
            hud.setBackground(g);
            hud.setVisibility(View.GONE);
            addView(hud, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP));
            ((FrameLayout.LayoutParams) hud.getLayoutParams()).topMargin = dp(40);
        }

        @Override
        public boolean onInterceptTouchEvent(android.view.MotionEvent e) {
            if (browseView != null) return false;
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    dragging = false;
                    horiz = false;
                    break;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (dragging) return true;
                    if (e.getPointerCount() > 1 || downY > getHeight() * 0.82f) break; // لا نتدخل في شريط التقدّم
                    float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
                    if (dy > slop * 2 && dy > dx * 1.5f && am != null) {
                        maxVol = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                        startVol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
                        downY = e.getY();
                        bright = downX < getWidth() / 2f; // النصف الأيسر = سطوع، الأيمن = صوت
                        if (bright) {
                            float cur = getWindow().getAttributes().screenBrightness;
                            if (cur < 0) {
                                try {
                                    cur = android.provider.Settings.System.getInt(getContentResolver(),
                                            android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f;
                                } catch (Exception ex) {
                                    cur = 0.5f;
                                }
                            }
                            startBr = cur;
                        }
                        dragging = true;
                        return true;
                    }
                    if (swipeSrc() != 0 && dx > slop * 3 && dx > dy * 1.5f) {
                        horiz = true;
                        dragging = true;
                        return true;
                    }
                    break;
                default:
                    break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent e) {
            if (!dragging) return true;
            if (horiz) {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_UP) {
                    final float dxx = e.getX() - downX;
                    if (Math.abs(dxx) > dp(90)) h.post(() -> swipeNav(isNextSwipe(dxx)));
                }
                if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
                    dragging = false;
                    horiz = false;
                }
                return true;
            }
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) {
                float range = Math.max(1f, getHeight() * 0.6f);
                float frac = (downY - e.getY()) / range;
                if (bright) {
                    float b = Math.max(0.02f, Math.min(1f, startBr + frac));
                    android.view.WindowManager.LayoutParams wl = getWindow().getAttributes();
                    wl.screenBrightness = b; // يخص نافذة التطبيق فقط
                    getWindow().setAttributes(wl);
                    hud.setText("\u2600 " + Math.round(b * 100) + "%");
                } else {
                    int notches = (int) ((downY - e.getY()) / dp(30)); // كل 30dp سحب = درجات الإعداد
                    int v = applyVolume(am, startVol + notches * volStep());
                    hud.setText((v == 0 ? "\uD83D\uDD07 " : "\uD83D\uDD0A ") + (maxVol > 0 ? v * 100 / maxVol : 0) + "%");
                }
                hud.setVisibility(View.VISIBLE);
                h.removeCallbacks(hideHud);
                h.postDelayed(hideHud, 800);
            } else if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP
                    || e.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL) {
                dragging = false;
            }
            return true;
        }
    }

    private void exitFullscreen() {
        if (fsView == null) return;
        h.removeCallbacks(fsFillTick);
        browseView = null;
        android.view.WindowManager.LayoutParams bl = getWindow().getAttributes();
        bl.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(bl);
        if (web != null && !pseudoFs) {
            web.evaluateJavascript(UNFILL_JS, null);
            web.evaluateJavascript(PSEUDO_JS.replace("%M%", "0").replace("%P%", "0"), null);
        }
        if (pseudoFs) {
            pseudoFs = false;
            h.removeCallbacks(pseudoTick);
            if (web != null) {
                web.evaluateJavascript(PSEUDO_JS.replace("%M%", "0").replace("%P%", "0"), null);
                web.getSettings().setMediaPlaybackRequiresUserGesture(true);
                if (web.getParent() == fsBox) fsBox.removeView(web);
                holder.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
            }
        }
        ((ViewGroup) getWindow().getDecorView()).removeView(fsBox);
        fsBox.removeAllViews();
        fsBox = null;
        micBtn = null;
        fsView = null;
        WebChromeClient.CustomViewCallback c = fsCb;
        fsCb = null;
        if (c != null) c.onCustomViewHidden();
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        setSystemBars(true);
    }

    @SuppressWarnings("deprecation")
    private void setSystemBars(boolean show) {
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController ic = getWindow().getInsetsController();
            if (ic == null) return;
            if (show) {
                ic.show(android.view.WindowInsets.Type.systemBars());
            } else {
                ic.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                ic.hide(android.view.WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(show ? View.SYSTEM_UI_FLAG_VISIBLE
                    : View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    private boolean perfMode() {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("perf", false);
    }

    private boolean hideShorts() {
        return getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("hide_shorts", true);
    }

    private void applyHide() {
        if (web == null) return;
        web.evaluateJavascript(FIX_JS, null);
        applyYou();
        applySubs();
        applyTitle();
        h.postDelayed(this::applyTitle, 1500);
        h.postDelayed(this::applyYou, 1500);
        h.postDelayed(this::applySubs, 1500);
        web.evaluateJavascript(hideShorts() ? (perfMode() ? HIDE_LITE : HIDE_JS) : SHOW_JS, null);
    }

    /** إن فُتحت صفحة Shorts والإخفاء مفعّل، نرجع للصفحة السابقة. */
    private void checkShorts(String url) {
        if (!hideShorts() || url == null) return;
        try {
            String p = Uri.parse(url).getPath();
            if (p != null && p.startsWith("/shorts")) {
                h.post(() -> {
                    if (web == null) return;
                    if (web.canGoBack()) web.goBack(); else web.loadUrl(HOME);
                    toast("Shorts مخفية (يمكن إلغاء الإخفاء من الإعدادات)");
                });
            }
        } catch (Exception ignored) {
        }
    }

    private String intentUrl(Intent i) {
        if (i == null) return null;
        String u = i.getStringExtra("url");
        if (u == null || u.length() > 2048) return null;
        try {
            return PlayerService.navAllowed(Uri.parse(u)) ? u : null;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int req, int res, Intent data) {
        if (Guard.handleResult(this, req, res)) return;
        super.onActivityResult(req, res, data);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        String u = intentUrl(i);
        if (u != null && web != null) web.loadUrl(u);
    }

    private void showLibraryMenu() {
        String[] items = {"اشترك محليًا بهذه القناة", "السجل", "الاشتراكات وأحدث الفيديوهات", "تحديث الصفحة"};
        new AlertDialog.Builder(this).setTitle("المكتبة").setItems(items, (d, which) -> {
            if (which == 0) subscribeHere();
            else if (which == 1) openLibrary(1);
            else if (which == 2) openLibrary(0);
            else if (web != null) web.reload();
        }).show();
    }

    private void openLibrary(int tab) {
        internalNav = true;
        startActivity(new Intent(this, LibraryActivity.class).putExtra("tab", tab));
    }

    private static String findChannel(String s) {
        if (s == null) return null;
        Matcher m = CH.matcher(s);
        return m.find() ? m.group(1) : null;
    }

    private static String unjson(String v) {
        if (v == null) return "";
        String x = v.trim();
        if (x.length() >= 2 && x.startsWith("\"") && x.endsWith("\"")) x = x.substring(1, x.length() - 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < x.length(); i++) {
            char c = x.charAt(i);
            if (c == '\\' && i + 1 < x.length()) {
                char n = x.charAt(++i);
                if (n == 'u' && i + 4 < x.length()) {
                    try {
                        sb.append((char) Integer.parseInt(x.substring(i + 1, i + 5), 16));
                        i += 4;
                        continue;
                    } catch (NumberFormatException ignored) {
                    }
                }
                sb.append(n == 'n' || n == 't' ? ' ' : n);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** اشتراك محلي بالقناة المفتوحة (يُحفظ على الجهاز فقط، لا علاقة له بحساب يوتيوب). يعمل من صفحة القناة أو قائمة التشغيل أو الفيديو. */
    private void subscribeHere() {
        if (web == null) return;
        final String js = "(function(){var UC=/UC[A-Za-z0-9_-]{22}/;"
                + "var l=document.querySelector('link[rel=canonical]');var canon=l?l.href:'';"
                + "var m=document.querySelector('meta[property=\"og:title\"]');"
                + "var title=(m?m.content:document.title)||'';"
                + "var id='',name='',handle='',hname='';"
                + "var cm=canon.match(/\\/channel\\/(UC[A-Za-z0-9_-]{22})/);"
                + "if(cm){id=cm[1];name=title;}"
                + "if(!id){var as=document.querySelectorAll('a[href]');"
                + "for(var i=0;i<as.length;i++){var h=as[i].getAttribute('href')||'';"
                + "var t=(as[i].textContent||'').replace(/\\s+/g,' ').trim();"
                + "var c=h.match(/^(?:https?:\\/\\/[^\\/]*)?\\/channel\\/(UC[A-Za-z0-9_-]{22})/);"
                + "if(c&&t){id=c[1];name=t;break;}"
                + "var hm=h.match(/^(?:https?:\\/\\/[^\\/]*)?(\\/@[^\\/?#]+)/);"
                + "if(hm&&t&&!handle){handle=hm[1];hname=t;}}}"
                + "var raw='';if(!id){var r=document.documentElement.innerHTML.match(/\"(?:channelId|externalId)\":\"(UC[A-Za-z0-9_-]{22})\"/);if(r)raw=r[1];}"
                + "return id+'|~|'+(id?name:hname)+'|~|'+handle+'|~|'+raw;})()";
        web.evaluateJavascript(js, val -> {
            String[] p = unjson(val).split("\\|~\\|", -1);
            String id = p.length > 0 ? p[0] : "";
            String name = p.length > 1 ? p[1] : "";
            String handle = p.length > 2 ? p[2] : "";
            String raw = p.length > 3 ? p[3] : "";
            if (name.endsWith(" - YouTube")) name = name.substring(0, name.length() - 10);
            if (id.isEmpty() && web != null) {
                String f = findChannel(web.getUrl());
                if (f != null) id = f;
            }
            if (!id.isEmpty()) {
                finishSub(id, name);
            } else if (handle.matches("/@[\\w.%-]+") && web != null) {
                // رابط @اسم: نجلب صفحة القناة من داخل الصفحة (نفس النطاق) لاستخراج المعرّف
                final String fb = name;
                web.evaluateJavascript("(function(){window.__ytbgCh='';fetch('" + handle + "',{credentials:'omit'})"
                        + ".then(function(r){return r.text()}).then(function(t){"
                        + "var m=t.match(/channel_id=(UC[A-Za-z0-9_-]{22})/)||t.match(/\"(?:channelId|externalId)\":\"(UC[A-Za-z0-9_-]{22})\"/)"
                        + "||t.match(/\\/channel\\/(UC[A-Za-z0-9_-]{22})/);"
                        + "var n=t.match(/<meta property=\"og:title\" content=\"([^\"]*)\"/);"
                        + "window.__ytbgCh=m?(m[1]+'|~|'+(n?n[1]:'')):'-';})"
                        + ".catch(function(){window.__ytbgCh='-'});return 1})()", null);
                pollSub(12, fb);
            } else if (!raw.isEmpty()) {
                finishSub(raw, name);
            } else {
                toast("افتح صفحة قناة أولًا");
            }
        });
    }

    private void pollSub(final int tries, final String fallback) {
        if (web == null) return;
        web.postDelayed(() -> {
            if (web == null) return;
            web.evaluateJavascript("(window.__ytbgCh||'')", v -> {
                String x = unjson(v);
                if (x.isEmpty()) {
                    if (tries > 0) pollSub(tries - 1, fallback);
                    else toast("تعذّر تحديد القناة");
                    return;
                }
                if (x.equals("-")) {
                    toast("تعذّر تحديد القناة");
                    return;
                }
                int k = x.indexOf("|~|");
                String id = k >= 0 ? x.substring(0, k) : x;
                String nm = k >= 0 ? android.text.Html.fromHtml(x.substring(k + 3)).toString().trim() : "";
                if (nm.endsWith(" - YouTube")) nm = nm.substring(0, nm.length() - 10);
                finishSub(id, nm.isEmpty() ? fallback : nm);
            });
        }, 500);
    }

    private void finishSub(String id, String name) {
        int r = LibraryActivity.addSub(getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE), id, name);
        toast(r == 1 ? "تمت إضافة القناة إلى الاشتراكات"
                : r == 0 ? "القناة مشتركة مسبقًا"
                : r == -1 ? "قائمة الاشتراكات ممتلئة (60)" : "تعذّر تحديد القناة");
    }

    private void openSettings() {
        internalNav = true;
        startActivity(new Intent(this, MainActivity.class));
    }

    /** يحدّث حالة أيقونة الخلفية ويتتبّع موضع فيديو الصفحة وهل يعمل. */
    private void updatePage() {
        if (web == null) return;
        String url = web.getUrl();
        boolean ok = url != null && (PlayerService.isPlayable(url) || PlayerService.isUnresolvedChannel(url));
        headBtn.setAlpha(ok ? 1f : 0.35f);
        final String vid = url == null ? null : PlayerService.parseVideoId(url);
        if (vid != null) {
            final SharedPreferences sp = getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE);
            final boolean resume = sp.getBoolean("resume", true);
            final int rs = resume ? PlayerService.resumeFor(sp, vid) : 0;
            web.evaluateJavascript("(function(id,rs){var v=document.querySelector('video');"
                    + "if(!v||!(v.duration>0))return '';var w=window;"
                    + "if(w.__yR!==id){if(rs>0&&v.currentTime<5){v.currentTime=rs;w.__yR=id;}"
                    + "else if(v.currentTime<5){w.__yR=id;}else return '';}"
                    + "return Math.floor(v.currentTime||0)+','+(v.paused?0:1)+','+Math.floor(v.duration||0);})('"
                    + vid + "'," + rs + ")", val -> {
                pageT = -1;
                pagePlaying = false;
                try {
                    String[] x = val.replace("\"", "").split(",");
                    if (x.length >= 3) {
                        int t = Integer.parseInt(x[0]);
                        int dur = Integer.parseInt(x[2]);
                        pageT = t;
                        pagePlaying = x[1].equals("1");
                        if (!vid.equals(curVid)) {
                            curVid = vid;
                            savedT = -1;
                        }
                        if (resume && web != null && vid.equals(PlayerService.parseVideoId(web.getUrl()))) {
                            if (dur > 0 && t >= dur - 15) {
                                if (savedT != 0) {
                                    PlayerService.putPos(sp, vid, 0);
                                    savedT = 0;
                                }
                            } else if (t >= 10 && Math.abs(t - savedT) >= 5) {
                                PlayerService.putPos(sp, vid, t);
                                savedT = t;
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            });
        } else {
            pagePlaying = false;
        }
    }

    /** يسجّل أي فيديو يُفتح داخل التطبيق في السجل (حتى لو لم يُشغَّل في الخلفية). */
    private void trackVideo(final String url) {
        final String id = PlayerService.parseVideoId(url);
        if (id == null || id.equals(lastLogged)) return;
        lastLogged = id;
        logVideoLater(id, 1500, true);
        logVideoLater(id, 4000, false);
    }

    private void logVideoLater(final String id, long delay, final boolean first) {
        h.postDelayed(() -> {
            if (web == null || !id.equals(PlayerService.parseVideoId(web.getUrl()))) return;
            web.evaluateJavascript("(function(){var m=document.querySelector('meta[property=\"og:title\"]');"
                    + "return (m&&m.content)?m.content:document.title;})()", val -> {
                String t = unjson(val).trim();
                if (t.endsWith(" - YouTube")) t = t.substring(0, t.length() - 10);
                if (t.equalsIgnoreCase("YouTube")) t = "";
                if (first || !t.isEmpty()) {
                    LibraryActivity.logHistory(getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE), id,
                            android.text.Html.fromHtml(t).toString());
                }
            });
        }, delay);
    }

    // ---------- ريموت بلوتوث / أزرار السماعة ----------
    private RemoteControl remote;
    private boolean resumedNow = false;
    private String lastRemSig = "";
    private int remTick = 0;
    private Toast lastSay;

    private boolean remoteOn() {
        return RemoteControl.enabled(this);
    }

    /** رسالة قصيرة واضحة تستبدل السابقة بدل أن تتراكم. */
    private void say(String m) {
        if (lastSay != null) lastSay.cancel();
        lastSay = Toast.makeText(this, m, Toast.LENGTH_SHORT);
        lastSay.show();
    }

    /** يفعّل جلسة الوسائط فقط وقت وجود فيديو مفتوح والتطبيق في المقدمة، حتى لا نسرق أزرار تطبيق موسيقى آخر. */
    private void ensureRemote() {
        boolean want = web != null && resumedNow && remoteOn() && PlayerService.parseVideoId(web.getUrl()) != null;
        if (!want) {
            if (remote != null) remote.setActive(false);
            return;
        }
        if (remote == null) remote = new RemoteControl(this, "ytbg-browser", cmd -> h.post(() -> onRemote(cmd)));
        String t = web.getTitle();
        t = t == null ? "" : t.replace(" - YouTube", "");
        String sig = pagePlaying + "|" + t + "|" + (browseView != null);
        if (!sig.equals(lastRemSig) || ++remTick % 5 == 0) {
            lastRemSig = sig;
            remote.setMeta(t, -1);
            remote.setState(pagePlaying, Math.max(0, pageT) * 1000L);
        }
        remote.setActive(true);
    }

    private String candTitle() {
        if (cIdx < 0 || cIdx >= cands.size()) return "";
        String[] c = cands.get(cIdx);
        return c[1].isEmpty() ? c[0] : c[1];
    }

    private void seekPage(int sign) {
        int sec = getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getInt("skip", 10);
        if (sec < 5 || sec > 60) sec = 10;
        web.evaluateJavascript("(function(){var v=document.querySelector('video');if(v)v.currentTime=Math.max(0,v.currentTime+("
                + (sign * sec) + "));})()", null);
        say((sign > 0 ? "\u23E9 تقديم " : "\u23EA ترجيع ") + sec + " ث");
    }

    private void playPausePage(final Boolean forcePlay) {
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        String mode = forcePlay == null ? "t" : (forcePlay ? "p" : "z");
        web.evaluateJavascript("(function(m){var v=document.querySelector('video');if(!v)return '';"
                + "if(m=='p'||(m=='t'&&v.paused)){var r=v.play();if(r&&r.catch)r.catch(function(){});return 'p';}"
                + "v.pause();return 'z';})('" + mode + "')", val -> {
            String r = val == null ? "" : val.replace("\"", "");
            if (r.equals("p")) say("\u25B6 تشغيل");
            else if (r.equals("z")) say("\u23F8 إيقاف مؤقت");
        });
    }

    /** يطبّق أمر الريموت: التالي/السابق = نفس السحب يمينًا/يسارًا (بطاقات)، وتشغيل = تشغيل البطاقة المعروضة. */
    private void onRemote(int cmd) {
        if (web == null) return;
        final boolean cards = browseView != null;
        switch (cmd) {
            case RemoteControl.NEXT:
            case RemoteControl.PREV: {
                final boolean next = cmd == RemoteControl.NEXT;
                if (cards) {
                    browseMove(next ? 1 : -1);
                } else if (swipeSrc() == 0) {
                    say("التبديل بين الفيديوهات معطّل من الإعدادات");
                } else if (fsView != null) {
                    say(next ? "\u23ED فتح البطاقات…" : "\u23EE فتح البطاقات…");
                    swipeNav(next);
                } else if (PlayerService.parseVideoId(web.getUrl()) != null) {
                    say("\u23ED فتح البطاقات…");
                    enterPseudoFullscreen();
                    h.postDelayed(() -> {
                        if (fsView != null && web != null && browseView == null) swipeNav(next);
                    }, 500);
                }
                break;
            }
            case RemoteControl.PLAY_PAUSE:
            case RemoteControl.PLAY:
                if (cards) {
                    say("\u25B6 " + candTitle());
                    playCandidate();
                } else {
                    playPausePage(cmd == RemoteControl.PLAY ? Boolean.TRUE : null);
                }
                break;
            case RemoteControl.PAUSE:
                if (!cards) playPausePage(Boolean.FALSE);
                break;
            case RemoteControl.STOP:
                if (cards) {
                    say("\u2715 إلغاء");
                    closeBrowse(true);
                } else {
                    playPausePage(Boolean.FALSE);
                }
                break;
            case RemoteControl.FWD:
                if (!cards) seekPage(1);
                break;
            case RemoteControl.REW:
                if (!cards) seekPage(-1);
                break;
            case RemoteControl.SPEED_UP:
            case RemoteControl.SPEED_DOWN:
                if (!cards) stepSpeed(cmd == RemoteControl.SPEED_UP);
                break;
            case RemoteControl.SPEED_TOGGLE:
                if (!cards) toggleSpeed();
                break;
            case RemoteControl.LIKE:
            case RemoteControl.DISLIKE:
                if (!cards) clickLike(cmd == RemoteControl.DISLIKE);
                break;
            case RemoteControl.VOL_UP:
            case RemoteControl.VOL_DOWN: {
                android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                if (am != null) {
                    am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                            cmd == RemoteControl.VOL_UP ? android.media.AudioManager.ADJUST_RAISE
                                    : android.media.AudioManager.ADJUST_LOWER,
                            android.media.AudioManager.FLAG_SHOW_UI);
                }
                break;
            }
        }
    }

    /** يبدّل بين السرعة العادية وآخر سرعة مختارة (أو 1.5x). */
    private void toggleSpeed() {
        web.evaluateJavascript("(function(){var v=document.querySelector('video');if(!v)return '';var w=window;"
                + "if(v.playbackRate!==1){w.__ytbgSp=v.playbackRate;v.playbackRate=1;}"
                + "else{v.playbackRate=w.__ytbgSp||1.5;}return String(v.playbackRate);})()",
                val -> {
                    String r = val == null ? "" : val.replace("\"", "");
                    if (!r.isEmpty()) say("\u23E9 " + r + "x");
                });
    }

    /** يضغط زر الإعجاب/عدم الإعجاب في صفحة المشاهدة (يعتمد على وصف الزر، قد يتغير مع تحديثات يوتيوب). */
    private void clickLike(final boolean dislike) {
        web.evaluateJavascript("(function(d){var bs=document.querySelectorAll('button[aria-label]');"
                + "var dis=/dislike|لم يعجبني|عدم الإعجاب|لا يعجبني/i,lk=/like|أعجبني|إعجاب/i;"
                + "for(var i=0;i<bs.length;i++){var a=bs[i].getAttribute('aria-label')||'';"
                + "if(d?dis.test(a):(lk.test(a)&&!dis.test(a))){bs[i].click();return 'ok';}}return '';})(" + dislike + ")",
                val -> say(val != null && val.contains("ok")
                        ? (dislike ? "\uD83D\uDC4E عدم إعجاب" : "\uD83D\uDC4D إعجاب")
                        : "تعذّر العثور على زر الإعجاب"));
    }

    /** يغيّر سرعة التشغيل درجة واحدة (0.5 … 2.0). */
    private void stepSpeed(final boolean up) {
        web.evaluateJavascript("(function(u){var v=document.querySelector('video');if(!v)return '';"
                + "var S=[0.5,0.75,1,1.25,1.5,1.75,2],i=0,d=1e9;"
                + "for(var k=0;k<S.length;k++){var x=Math.abs(S[k]-v.playbackRate);if(x<d){d=x;i=k;}}"
                + "i=Math.max(0,Math.min(S.length-1,i+(u?1:-1)));v.playbackRate=S[i];return String(S[i]);})(" + up + ")",
                val -> {
                    String r = val == null ? "" : val.replace("\"", "");
                    if (!r.isEmpty()) say("\u23E9 " + r + "x");
                });
    }

    /** مفاتيح الوسائط دائمًا، ومفاتيح الأسهم/Enter/PageUp/PageDown فقط أثناء ملء الشاشة أو البطاقات (دون حقول الإدخال). */
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        if (remoteExtras(e)) return true;
        if (web != null && fsView == null && browseView == null) {
            int kk = e.getKeyCode();
            boolean dpad = kk == android.view.KeyEvent.KEYCODE_DPAD_UP || kk == android.view.KeyEvent.KEYCODE_DPAD_DOWN
                    || kk == android.view.KeyEvent.KEYCODE_DPAD_LEFT || kk == android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                    || kk == android.view.KeyEvent.KEYCODE_DPAD_CENTER;
            if (dpad) {
                if (topBarView != null && topBarView.hasFocus()) {
                    if (kk == android.view.KeyEvent.KEYCODE_DPAD_DOWN) {
                        if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                            topBarView.clearFocus();
                            web.requestFocus();
                        }
                        return true;
                    }
                    return super.dispatchKeyEvent(e);
                }
                if (prefD("tv_nav", true) && !(getCurrentFocus() instanceof android.widget.EditText)) {
                    if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                        if (kk == android.view.KeyEvent.KEYCODE_DPAD_CENTER) {
                            if (e.getRepeatCount() == 0) tvNav("ok");
                        } else {
                            tvNav(kk == android.view.KeyEvent.KEYCODE_DPAD_UP ? "up"
                                    : kk == android.view.KeyEvent.KEYCODE_DPAD_DOWN ? "down"
                                    : kk == android.view.KeyEvent.KEYCODE_DPAD_LEFT ? "left" : "right");
                        }
                    }
                    return true;
                }
            }
        }
        if (web != null && remoteOn()) {
            int k = e.getKeyCode();
            int cmd = RemoteControl.mediaKeyToCmd(k);
            boolean padMode = fsView != null || browseView != null;
            View fcs = getCurrentFocus();
            boolean typing = fcs instanceof android.widget.EditText;
            if (cmd != 0 && k != android.view.KeyEvent.KEYCODE_MEDIA_NEXT && k != android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    && k != android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD && k != android.view.KeyEvent.KEYCODE_MEDIA_REWIND) {
                // تشغيل/إيقاف... تبقى كما هي
            } else if (cmd != 0) {
                int m = RemoteControl.mappedCmd(this, k);
                if (m != 0) cmd = m;
            }
            if (k >= android.view.KeyEvent.KEYCODE_0 && k <= android.view.KeyEvent.KEYCODE_9
                    && fsView != null && browseView == null && !typing && prefB("num_seek")) {
                if (e.getAction() == android.view.KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) seekPct(k - android.view.KeyEvent.KEYCODE_0);
                return true;
            }
            int okLong = getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getInt("ok_long", 0); // 0 = قائمة الخيارات، 1 سرعة، 2 إعجاب، 3 بلا وظيفة
            boolean okKey = k == android.view.KeyEvent.KEYCODE_DPAD_CENTER || k == android.view.KeyEvent.KEYCODE_ENTER
                    || k == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER || k == android.view.KeyEvent.KEYCODE_BUTTON_A
                    || k == android.view.KeyEvent.KEYCODE_SPACE;
            if (okLong != 3 && okKey && padMode && !typing) {
                if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                    if (e.getRepeatCount() == 0) okLongDone = false;
                    else if (e.getRepeatCount() == 1 && !okLongDone) {
                        okLongDone = true;
                        { if (okLong == 0) quickMenu(); else onRemote(okLong == 1 ? RemoteControl.SPEED_TOGGLE : RemoteControl.LIKE); }
                    }
                } else if (e.getAction() == android.view.KeyEvent.ACTION_UP) {
                    if (!okLongDone) onRemote(RemoteControl.PLAY_PAUSE);
                    okLongDone = false;
                }
                return true;
            }
            if (cmd == 0 && padMode && !typing) {
                cmd = RemoteControl.padKeyToCmd(k);
                int m = RemoteControl.mappedCmd(this, k);
                if (m != 0) cmd = m;
                else if (k == android.view.KeyEvent.KEYCODE_DPAD_UP) cmd = RemoteControl.VOL_UP;
                else if (k == android.view.KeyEvent.KEYCODE_DPAD_DOWN) cmd = RemoteControl.VOL_DOWN;
                // أزرار أجهزة الألعاب: B / Esc = رجوع
                if (cmd == 0 && (k == android.view.KeyEvent.KEYCODE_BUTTON_B || k == android.view.KeyEvent.KEYCODE_ESCAPE)) {
                    if (e.getAction() == android.view.KeyEvent.ACTION_UP) onBackPressed();
                    return true;
                }
            }
            if (cmd != 0) {
                if (e.getAction() == android.view.KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) onRemote(cmd);
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    // ---------- إضافات ريموت الأشعة تحت الحمراء ----------
    private static final String HELP_TEXT =
            "• الأسهم: تحريك الإطار بين العناصر، وOK للفتح.\n"
            + "• على الفيديو: OK تشغيل/إيقاف، يمين/يسار تقديم وترجيع 10 ثوانٍ.\n"
            + "• ملء الشاشة: يمين/يسار تنقل بين الفيديوهات، أعلى/أسفل الصوت، OK تشغيل/إيقاف.\n"
            + "• ضغطة طويلة على OK (ملء الشاشة) أو زر القائمة: قائمة خيارات الفيديو.\n"
            + "• الأحمر: الرئيسية  •  الأخضر: بحث  •  الأصفر: التنزيلات  •  الأزرق: الإعدادات.\n"
            + "• INFO أو HELP: هذه المساعدة.\n"
            + "• رجوع: العودة خطوة.";

    /** يعالج أزرار القائمة والمعلومات والألوان. يعيد true إذا استهلك الحدث. */
    private boolean remoteExtras(android.view.KeyEvent e) {
        if (web == null) return false;
        int k = e.getKeyCode();
        boolean menu = k == android.view.KeyEvent.KEYCODE_MENU;
        boolean help = k == android.view.KeyEvent.KEYCODE_INFO || k == android.view.KeyEvent.KEYCODE_HELP;
        boolean color = k == android.view.KeyEvent.KEYCODE_PROG_RED || k == android.view.KeyEvent.KEYCODE_PROG_GREEN
                || k == android.view.KeyEvent.KEYCODE_PROG_YELLOW || k == android.view.KeyEvent.KEYCODE_PROG_BLUE;
        if (!menu && !help && !color) return false;
        if (e.getAction() != android.view.KeyEvent.ACTION_UP) return true;
        if (menu) quickMenu();
        else if (help) showHelp();
        else if (k == android.view.KeyEvent.KEYCODE_PROG_RED) web.loadUrl(HOME);
        else if (k == android.view.KeyEvent.KEYCODE_PROG_GREEN) searchDialog();
        else if (k == android.view.KeyEvent.KEYCODE_PROG_YELLOW) startActivity(new Intent(this, OfflineActivity.class));
        else openSettings();
        return true;
    }

    private void showHelp() {
        new android.app.AlertDialog.Builder(this).setTitle("مساعدة الريموت")
                .setMessage(HELP_TEXT).setPositiveButton("إغلاق", null).show();
    }

    /** يضغط أول زر ظاهر يطابق وصفه أو نصه التعبير المعطى. */
    private void pageClick(String regex, final String fail) {
        web.evaluateJavascript("(function(r){var re=new RegExp(r,'i');var a=document.querySelectorAll('button,a,[role=button]');"
                + "for(var i=0;i<a.length;i++){var t=(a[i].getAttribute('aria-label')||'')+' '+(a[i].textContent||'');"
                + "var b=a[i].getBoundingClientRect();if(b.width>0&&b.height>0&&re.test(t)){a[i].click();return 'ok';}}return '';})("
                + org.json.JSONObject.quote(regex) + ")",
                val -> { if (val == null || !val.contains("ok")) say(fail); });
    }

    private void quickMenu() {
        final String[] names = {"👍 إعجاب", "👎 عدم إعجاب", "⏩ سرعة أعلى", "⏪ سرعة أقل", "🔤 الترجمة", "💬 التعليقات",
                "ℹ️ الوصف", "⬇ تنزيل في يوتيوب الرسمي", "🔍 بحث", "🏠 الرئيسية", "📁 التنزيلات (دون إنترنت)",
                "⚙ الإعدادات", "🎛 اختبار أزرار الريموت", "❓ مساعدة"};
        new android.app.AlertDialog.Builder(this).setTitle("خيارات")
                .setItems(names, (d, i) -> {
                    switch (i) {
                        case 0: clickLike(false); break;
                        case 1: clickLike(true); break;
                        case 2: onRemote(RemoteControl.SPEED_UP); break;
                        case 3: onRemote(RemoteControl.SPEED_DOWN); break;
                        case 4: pageClick("caption|subtitle|ترجمة|cc", "تعذّر العثور على زر الترجمة"); break;
                        case 5:
                            web.evaluateJavascript("(function(){var c=document.querySelector('ytm-comments-entry-point-header-renderer,ytd-comments,#comments');"
                                    + "if(!c)return '';c.scrollIntoView({block:'center'});var b=c.querySelector('button,a,[role=button]');if(b)b.click();return 'ok';})()",
                                    val -> { if (val == null || !val.contains("ok")) say("افتح فيديو أولًا"); });
                            break;
                        case 6: pageClick("description|الوصف|المزيد|more", "تعذّر العثور على الوصف"); break;
                        case 7: openInYoutubeApp(); break;
                        case 8: searchDialog(); break;
                        case 9: web.loadUrl(HOME); break;
                        case 10: startActivity(new Intent(this, OfflineActivity.class)); break;
                        case 11: openSettings(); break;
                        case 12: remoteTest(); break;
                        default: showHelp(); break;
                    }
                }).show();
    }

    private static final String[] KB_AR = {"ضصثقفغعهخحج", "شسيبلاتنمكط", "ئءؤرلاىةوزظ", "ذدأإآ"};
    private static final String[] KB_EN = {"qwertyuiop", "asdfghjkl", "zxcvbnm", "0123456789"};

    /** لوحة حروف تُختار بالأسهم دون لوحة مفاتيح النظام. */
    private void searchDialog() {
        final StringBuilder q = new StringBuilder();
        final boolean[] ar = {true};
        final android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        box.setPadding(dp(8), dp(8), dp(8), dp(8));
        final android.widget.TextView shown = new android.widget.TextView(this);
        shown.setTextSize(22);
        shown.setGravity(android.view.Gravity.CENTER);
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this).setView(box).create();
        final Runnable[] build = new Runnable[1];
        build[0] = () -> {
            box.removeAllViews();
            shown.setText(q.length() == 0 ? "اكتب بحثك" : q.toString());
            box.addView(shown);
            for (String row : ar[0] ? KB_AR : KB_EN) {
                android.widget.LinearLayout line = new android.widget.LinearLayout(this);
                for (char c : row.toCharArray()) line.addView(keyButton(String.valueOf(c), () -> { q.append(c); build[0].run(); }));
                box.addView(line);
            }
            android.widget.LinearLayout last = new android.widget.LinearLayout(this);
            last.addView(keyButton(ar[0] ? "EN" : "ع", () -> { ar[0] = !ar[0]; build[0].run(); }));
            last.addView(keyButton("␣", () -> { q.append(' '); build[0].run(); }));
            last.addView(keyButton("⌫", () -> { if (q.length() > 0) q.deleteCharAt(q.length() - 1); build[0].run(); }));
            last.addView(keyButton("بحث", () -> {
                if (q.toString().trim().isEmpty()) return;
                dlg.dismiss();
                web.loadUrl("https://m.youtube.com/results?hl=ar&search_query=" + Uri.encode(q.toString().trim()));
            }));
            box.addView(last);
            if (box.getChildCount() > 1) box.getChildAt(1).requestFocus();
        };
        build[0].run();
        dlg.show();
    }

    private android.widget.Button keyButton(String label, Runnable action) {
        android.widget.Button b = new android.widget.Button(this);
        b.setText(label);
        b.setTextSize(18);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(0, 0, 0, 0);
        b.setLayoutParams(new android.widget.LinearLayout.LayoutParams(0, dp(48), 1f));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    /** يعرض اسم كل زر يصل من الريموت لمعرفة ما يرسله ريموتك فعلًا. */
    private void remoteTest() {
        final android.widget.TextView t = new android.widget.TextView(this);
        t.setTextSize(18);
        t.setPadding(dp(16), dp(16), dp(16), dp(16));
        t.setText("اضغط أي زر في ريموتك.\nرجوع لإغلاق الاختبار.");
        final java.util.LinkedList<String> last = new java.util.LinkedList<>();
        new android.app.AlertDialog.Builder(this).setTitle("اختبار الريموت").setView(t)
                .setOnKeyListener((d, k, ev) -> {
                    if (k == android.view.KeyEvent.KEYCODE_BACK) return false;
                    if (ev.getAction() == android.view.KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
                        last.addFirst(android.view.KeyEvent.keyCodeToString(k) + "  (" + k + ")");
                        while (last.size() > 8) last.removeLast();
                        t.setText(android.text.TextUtils.join("\n", last));
                    }
                    return true;
                }).show();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /** يبدأ التشغيل في الخلفية للصفحة المفتوحة: فيديو، قائمة تشغيل، أو قناة. */
    /** يفتح الفيديو الحالي في تطبيق يوتيوب الرسمي، حيث يتوفر زر «تنزيل» رسميًا إن كان متاحًا للحساب. */
    private void openInYoutubeApp() {
        String url = web == null ? null : web.getUrl();
        String id = PlayerService.parseVideoId(url);
        if (id == null) {
            toast("افتح فيديو أولًا");
            return;
        }
        Uri u = Uri.parse("https://www.youtube.com/watch?v=" + id);
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u).setPackage("com.google.android.youtube"));
        } catch (Exception e) {
            toast("تطبيق يوتيوب الرسمي غير مثبّت");
        }
    }

    private void playBackground() {
        final String url = web.getUrl();
        if (url == null) {
            toast("\u0627\u0646\u062A\u0638\u0631 \u062A\u062D\u0645\u064A\u0644 \u0627\u0644\u0635\u0641\u062D\u0629");
            return;
        }
        if (PlayerService.parseVideoId(url) != null) {
            // نأخذ موضع المشاهدة الحالي ونوقف فيديو الصفحة حتى لا يتكرر الصوت
            web.evaluateJavascript("(function(){var v=document.querySelector('video');"
                    + "if(!v)return -1;var t=Math.floor(v.currentTime||0);v.pause();return t;})()", val -> {
                int t = -1;
                try {
                    t = Integer.parseInt(val.trim());
                } catch (Exception ignored) {
                }
                startBg(url, t >= 3 ? t : -1);
            });
        } else if (PlayerService.parseListId(url) != null) {
            startBg(url, -1);
        } else if (PlayerService.isUnresolvedChannel(url)) {
            // قناة بصيغة @اسم: نقرأ الرابط الأساسي (canonical) الذي يحوي معرّف القناة UC…
            web.evaluateJavascript("(function(){var l=document.querySelector('link[rel=canonical]');"
                    + "return l?l.href:'';})()", val -> {
                String c = val == null ? "" : val.replace("\"", "");
                if (PlayerService.parseListId(c) != null) {
                    startBg(c, -1);
                } else {
                    toast("\u062A\u0639\u0630\u0651\u0631 \u062A\u062D\u062F\u064A\u062F \u0627\u0644\u0642\u0646\u0627\u0629\u060C \u0627\u0641\u062A\u062D \u0641\u064A\u062F\u064A\u0648 \u0623\u0648 \u0642\u0627\u0626\u0645\u0629 \u062A\u0634\u063A\u064A\u0644 \u0645\u0646\u0647\u0627");
                }
            });
        } else {
            toast("\u0627\u0641\u062A\u062D \u0641\u064A\u062F\u064A\u0648 \u0623\u0648 \u0642\u0627\u0626\u0645\u0629 \u062A\u0634\u063A\u064A\u0644 \u0623\u0648 \u0642\u0646\u0627\u0629 \u0623\u0648\u0644\u064B\u0627");
        }
    }

    private void startBg(String url, int start) {
        startBg(url, start, true);
    }

    private void startBg(String url, int start, boolean say) {
        Intent i = new Intent(this, PlayerService.class)
                .setAction(PlayerService.A_PLAY)
                .putExtra(PlayerService.EXTRA_URL, url)
                .putExtra(PlayerService.EXTRA_START, start);
        Compat.startFg(this, i);
        if (say) toast("\u0628\u062F\u0623 \u0627\u0644\u062A\u0634\u063A\u064A\u0644 \u0641\u064A \u0627\u0644\u062E\u0644\u0641\u064A\u0629");
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Guard.onResume(this);
        internalNav = false;
        resumedNow = true;
        voiceAsked = false;
        if (web != null) web.onResume();
        applyTitle();
        if (web != null && mobileUa() != lastMobile) {
            lastMobile = mobileUa();
            uaSign = false;
            web.getSettings().setUserAgentString(lastMobile ? toMobile(defUa) : defUa);
            lastHide = hideShorts();
            web.reload();
        } else if (hideShorts() != lastHide || perfMode() != lastPerf) {
            lastHide = hideShorts();
            lastPerf = perfMode();
            if (web != null) web.reload();
        }
        h.post(tick);
    }

    @Override
    protected void onPause() {
        Guard.onPause();
        try { CookieManager.getInstance().flush(); } catch (Exception ignored) { } // يحفظ جلسة الدخول
        h.removeCallbacks(tick);
        resumedNow = false;
        if (remote != null) remote.setActive(false);
        if (voice != null) voice.stop();
        cancelVoiceSearch();
        // مغادرة التطبيق أثناء تشغيل فيديو: أكمل في الخلفية تلقائيًا من نفس الموضع
        String cur = web == null ? null : web.getUrl();
        boolean auto = !internalNav && !isFinishing()
                && getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("auto_bg", true);
        if (auto && pagePlaying && cur != null && PlayerService.parseVideoId(cur) != null) {
            startBg(cur, pageT >= 3 ? pageT : -1, false);
            web.evaluateJavascript("(function(){var v=document.querySelector('video');if(v)v.pause();})()", null);
        }
        pagePlaying = false;
        if (web != null) web.onPause(); // لا نستدعي pauseTimers حتى لا نوقف مشغّل الخلفية
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (vsActive && browseView == null && fsView == null) {
            vsStop();
            return;
        }
        if (browseView != null) {
            closeBrowse(true);
        } else if (fsView != null) {
            exitFullscreen();
        } else if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            long now = System.currentTimeMillis();
            if (getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("back_double", false)
                    && now - lastBack > 2000) {
                lastBack = now;
                say("اضغط رجوع مرة أخرى للخروج");
                return;
            }
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (rs != null) {
            rs.stop();
            rs = null;
        }
        if (remote != null) {
            remote.release();
            remote = null;
        }
        if (voice != null) {
            voice.release();
            voice = null;
        }
        cancelVoiceSearch();
        exitFullscreen();
        h.removeCallbacksAndMessages(null);
        if (web != null) {
            holder.removeAllViews();
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
