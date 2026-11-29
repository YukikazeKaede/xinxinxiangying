package cn.xinxinxiangying.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.*;
import android.widget.*;
import org.json.JSONTokener;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** User-operated school website session; reuses only explicitly remembered credentials on the school's own CAS form. */
public final class SchoolWebActivity extends Activity {
    private WebView web;
    private String paymentOwner="";private boolean paymentReady,retainPayment;
    private boolean authenticationAccepted;
    private boolean cardForeground,cardExpired;
    private volatile boolean cardGatewayAllowed;
    private boolean cardPaying,cardResetAfterPay;
    private int cardPayId;
    private com.alipay.sdk.app.PayTask cardPayTask;
    private Runnable cardPoll;
    private int cardWatchId;
    private boolean autoSync, autoStopped, autoQueryStarted, rememberLogin;
    private boolean waitingForUser, sessionOnly, manualLoginSubmitted, passwordFromStore;
    private String pendingUsername="", pendingPassword="", loginScript="", navigationScript="",sessionScript="";
    private String returnService="";
    private int autoLoginAttempts, autoPolls, loginPolls, menuPolls, pageVersion;
    private int sessionRecoveryAttempts;
    private long authFlowId;
    private View syncOverlay;
    private final android.os.Handler autoHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private TextView status;
    private ProgressBar progress;
    private String service;
    private boolean postgraduate;
    private boolean navigationFailed;
    private boolean debuggable;
    private String timetableScript;
    private String timetableQueryScript;
    private String timetableApiScript;
    private boolean importing;
    private boolean manualMode;
    private boolean manualAfterNav;
    private int manualPages;
    private int navErrors;
    private String manualHint="";
    private String lastQueryState="";
    private String academicService;
    private boolean syncAll;
    private boolean mainPreviewed, portalEntryPending;
    private int secondStage;
    private boolean secondReading, secondOpened;
    private boolean secondSyncStarted, syncIncomplete;
    private boolean electricityRoomRestored;
    private String syncStage;
    private String academicScript;
    private String academicXnm="";
    private String academicXqm="";
    private String lastAcademicState="";
    // 验证码：本机识别与放大输入兜底。两个开关都在 SharedPreferences 里，默认开启；
    // 关闭时这条路径不创建 solver、不改任何既有状态，行为与 0.7.6 一致。
    private static final int CAPTCHA_ATTEMPTS=2;
    // 验证码图在页面 ready 之后才异步加载：等约 2 秒再判失败。
    private static final int CAPTCHA_IMAGE_RETRIES=8;
    private static final long CAPTCHA_IMAGE_DELAY=250L;
    private CaptchaSolver captchaSolver;
    private boolean captchaSolverFailed;
    private boolean captchaSelfTest;
    private final java.util.concurrent.ExecutorService captchaWorker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile boolean captchaDestroyed;
    private int captchaBusyVersion=-1;
    private int autoCaptchaAttempts;
    private String captchaImage="";
    private String captchaScript="";
    private void log(String message){ if(!debuggable) return; android.util.Log.i("xinxinsync",message); }
    private Button importButton, confirmElectricityRoom;
    private int electricityRead;
    private boolean electricitySsoAttempted;
    private org.json.JSONObject electricityRoom;
    private org.json.JSONObject electricityMatch;
    private ElectricityStore electricityStore;
    private int dp(int v) { return (int)(getResources().getDisplayMetrics().density*v+.5f); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        CampusUi.window(this);
        debuggable=(getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0;
        service=getIntent().getStringExtra("service"); if(service==null) service="auth";
        postgraduate=getIntent().getBooleanExtra("postgraduate",false);
        autoSync=getIntent().getBooleanExtra("autoSync",false);
        // 成绩、考试与课表同一套登录与读取流程，只是最后取的学校接口不同。
        if(getIntent().getBooleanExtra("academicSync",false)&&SchoolCatalog.isAcademic(service)&&!"timetable".equals(service)){academicService=service;autoSync=true;}
        if(autoSync){
            authFlowId=getIntent().getLongExtra("authFlowId",0);
            if(state!=null&&!SchoolSession.reauthActive())authFlowId=0;
            if(authFlowId==0){
                if(!SchoolSession.beginReauth(this,service)){finish();return;}
                authFlowId=SchoolSession.currentReauthId();getIntent().putExtra("authFlowId",authFlowId);
            }else if(authFlowId!=SchoolSession.currentReauthId()){finish();return;}
        }
        syncAll=getIntent().getBooleanExtra("syncAll",false)&&"timetable".equals(service)&&autoSync&&!postgraduate;
        sessionOnly=getIntent().getBooleanExtra("sessionOnly",false);
        returnService=getIntent().getStringExtra("returnService");
        if(returnService==null||returnService.isEmpty())returnService=service;
        if(!autoSync&&!AppSession.require(this,service))return;
        pendingUsername=getIntent().getStringExtra("username");if(pendingUsername==null)pendingUsername="";
        if(pendingUsername.isEmpty())pendingUsername=new SchoolAccount(this).username(postgraduate);
        pendingPassword=getIntent().getStringExtra("password");if(pendingPassword==null)pendingPassword="";
        rememberLogin=getIntent().getBooleanExtra("remember",false);
        passwordFromStore=getIntent().getBooleanExtra("passwordFromStore",false);
        getIntent().removeExtra("password");
        // 手动浏览学校服务时也可能落到统一认证页，记住密码的用户可以只补验证码。
        loginScript=readAsset("school-login.js");
        captchaScript=readAsset("school-captcha.js");
        if(autoSync){navigationScript=readAsset("timetable-navigate.js");sessionScript=readAsset("school-session.js");}
        if(academicService!=null)academicScript=assetOrNull("academic-api.js");
        if(syncAll)academicScript=assetOrNull("academic-api.js");
        academicXnm=getIntent().getStringExtra("academicXnm");if(academicXnm==null)academicXnm="";
        academicXqm=getIntent().getStringExtra("academicXqm");if(academicXqm==null)academicXqm="";
        if("timetable".equals(service)) {
            timetableScript=assetOrNull("timetable-extract.js");
            timetableQueryScript=assetOrNull("timetable-query.js");
            timetableApiScript=assetOrNull("timetable-api.js");
        }
        LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(CampusUi.BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(android.os.Build.VERSION.SDK_INT>=30) {
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars());
                root.setPadding(0,bars.top,0,bars.bottom);
            }
            return insets;
        });
        LinearLayout bar=new LinearLayout(this);bar.setBackgroundColor(android.graphics.Color.WHITE);bar.setGravity(android.view.Gravity.CENTER_VERTICAL);bar.setPadding(dp(12),dp(10),dp(12),dp(10));
        LinearLayout back=new LinearLayout(this);back.setGravity(android.view.Gravity.CENTER);back.setBackground(CampusUi.ripple(this,android.graphics.Color.WHITE,6));back.addView(new CampusUi.Icon(this,"back",CampusUi.GREEN),new LinearLayout.LayoutParams(dp(22),dp(22)));back.setContentDescription("返回");back.setFocusable(true);back.setOnClickListener(v->leaveSchool());bar.addView(back,new LinearLayout.LayoutParams(dp(44),dp(44)));
        TextView title=CampusUi.text(this,autoSync?"同步学校数据":"auth".equals(service)?"学校统一认证":SchoolCatalog.title(service),18,CampusUi.INK);title.setTypeface(null,android.graphics.Typeface.BOLD);title.setPadding(dp(14),0,dp(4),0);bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if("timetable".equals(service)){
            importButton=CampusUi.button(this,autoSync?"手动导入":"导入",true,v->manualImport());bar.addView(importButton,new LinearLayout.LayoutParams(-2,dp(44)));
            if(autoSync)importButton.setVisibility(View.GONE);
        }
        if(isElectricityQuery()){
            electricityStore=new ElectricityStore(this);
            if(choosesElectricityRoom()){
                confirmElectricityRoom=CampusUi.button(this,"使用此宿舍",true,v->savePortalElectricity(electricityRoom));
                confirmElectricityRoom.setVisibility(View.GONE);
                bar.addView(confirmElectricityRoom,new LinearLayout.LayoutParams(-2,dp(44)));
            }
        }
        LinearLayout more=new LinearLayout(this);more.setGravity(android.view.Gravity.CENTER);more.setBackground(CampusUi.ripple(this,android.graphics.Color.WHITE,6));more.addView(new CampusUi.Icon(this,"more",CampusUi.GREEN),new LinearLayout.LayoutParams(dp(22),dp(22)));more.setContentDescription("更多");more.setFocusable(true);more.setOnClickListener(v->showMenu());bar.addView(more,new LinearLayout.LayoutParams(dp(44),dp(44)));root.addView(bar);
        if(autoSync)more.setOnClickListener(v->showCaptchaSettings());
        status=CampusUi.text(this,"正在验证学校账号…",11,CampusUi.MUTED);status.setPadding(dp(20),dp(2),dp(20),dp(10));status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);if(!autoSync)root.addView(status);
        if(SchoolCatalog.isAcademic(service)&&!autoSync){
            LinearLayout guide=CampusUi.column(this);guide.setPadding(dp(15),dp(12),dp(15),dp(12));guide.setBackground(CampusUi.shape(this,CampusUi.SOFT,8));
            TextView guideTitle=CampusUi.text(this,syncAll?"正在同步课表、成绩、考试与第二课堂":autoSync?(academicService!=null?"正在读取学校数据":"正在为你获取课表"):"timetable".equals(service)?"登录 · 查询 · 导入":"在学校系统中查看",13,CampusUi.GREEN);guideTitle.setTypeface(null,android.graphics.Typeface.BOLD);guide.addView(guideTitle);
            TextView hint=CampusUi.text(this,academicService!=null?"登录成功后自动读取并保存在本机，之后打开即可离线查看。验证码或二次验证请在学校页面完成；读取失败时原有记录不会改变。":syncAll?"登录成功后自动读取并保存课表、学分绩点、考试安排与第二课堂学分。验证码或二次验证请在学校页面完成；某一项读取失败不影响其它数据。":autoSync?"登录成功后自动读取并保存课表。验证码或二次验证请在学校页面完成；若没有自动完成，可在学校页面打开“学生课表查询（按周次）”，再点右上角“手动导入”。":"timetable".equals(service)?"打开个人课表，选择学期并查询，再点右上角“导入”。":(postgraduate?"研究生":"本科生")+"：登录后选择对应菜单；可在“更多”中返回学校首页。",12,CampusUi.INK);hint.setLineSpacing(dp(3),1);hint.setPadding(0,dp(5),0,0);guide.addView(hint);
            LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-1,-2);gp.setMargins(dp(14),0,dp(14),dp(12));root.addView(guide,gp);
        }
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(CampusUi.GREEN));if(!autoSync)root.addView(progress,new LinearLayout.LayoutParams(-1,dp(2)));
        if("code".equals(service)&&!autoSync){paymentOwner=PaymentCodeWebView.owner(this,postgraduate);web=PaymentCodeWebView.obtain(this,paymentOwner);web.setVisibility(View.INVISIBLE);}
        else web=new WebView(this);
        if(autoSync){FrameLayout stage=new FrameLayout(this);stage.addView(web,new FrameLayout.LayoutParams(-1,-1));syncOverlay=new SyncProgressView(this,status);stage.addView(syncOverlay,new FrameLayout.LayoutParams(-1,-1));root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));web.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);}
        else root.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        WebSettings settings=web.getSettings(); settings.setJavaScriptEnabled(true); settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false); settings.setAllowContentAccess(false); settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false); settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSaveFormData(false);
        settings.setBuiltInZoomControls(true); settings.setDisplayZoomControls(false); settings.setLoadWithOverviewMode(true); settings.setUseWideViewPort(true);
        if(android.os.Build.VERSION.SDK_INT>=26) settings.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true); CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        WebView.setWebContentsDebuggingEnabled(debuggable);
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView view,int value) { progress.setProgress(value); progress.setVisibility(value>=100?View.GONE:View.VISIBLE); }
            @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage message) {
                log("console "+safeUrl(message.sourceId())+":"+message.lineNumber());return true;
            }
        });
        web.setWebViewClient(new WebViewClient(){
            @Override public void doUpdateVisitedHistory(WebView view,String url,boolean reload) {
                if(view!=web)return;
                updateElectricityPage(view,url);
                if(secondStage!=2)return;
                autoHandler.postDelayed(()->{
                    if(secondStage==2&&web==view&&url.equals(view.getUrl())&&!isFinishing())
                        advanceBackgroundSecond(url);
                },1000);
            }

            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request) {
                if(request.isForMainFrame()&&!isAllowedMainUrl(request.getUrl().toString())) {
                    // Leave the observed payment POST to WebView: replacing it with loadUrl would discard its body.
                    runOnUiThread(()->status.setText("已停止外部页面 · 可在浏览器中继续"));
                    return new WebResourceResponse("text/plain","UTF-8",403,"External navigation blocked",java.util.Collections.emptyMap(),new java.io.ByteArrayInputStream(new byte[0]));
                }
                return null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request) {
                String url=request.getUrl().toString();
                if(isAllowedMainUrl(url)) return false;
                if(request.isForMainFrame()||("card".equals(service)&&isPaymentLink(url))) confirmExternal(url);
                return true;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,String url) {
                if(isAllowedMainUrl(url)) return false; confirmExternal(url); return true;
            }
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap icon) {
                if(electricityRoomRestored)view.setEnabled(true);
                paymentReady=false;cardExpired=false;stopCardWatch();
                navigationFailed=false;pageVersion++;
                captchaBusyVersion=-1;captchaImage="";
                if(!SessionPolicy.isAuthHost(Uri.parse(url).getHost()))manualLoginSubmitted=false;
                if(isElectricityQuery()){
                    electricityRead++;
                    electricityRoom=null;
                    if(confirmElectricityRoom!=null)confirmElectricityRoom.setVisibility(View.GONE);
                    if(isElectricityRechargePage(url))view.setVisibility(View.INVISIBLE);
                }
                log("start "+pageVersion+" "+safeUrl(url));
                boolean allowed=isAllowedMainUrl(url);
                cardGatewayAllowed=usesCampusPayment()&&(SchoolCatalog.isSchoolUrl(url)&&"ecard.sit.edu.cn".equals(Uri.parse(url).getHost())
                    ||allowed&&SchoolCatalog.isCardPaymentGateway(url));
                if(!allowed) {
                    if("electricity".equals(service)){
                        showElectricityError(view,"学校电费页面跳转异常，请返回后重试");
                        return;
                    }
                    navigationFailed=true; view.stopLoading(); status.setText("已停止外部页面 · 可在浏览器中继续"); return;
                }
                status.setText(autoSync?currentSyncTask():"electricity".equals(service)?"正在打开学校电费…":"正在连接 · "+safeHost(url));
            }
            @Override public void onPageCommitVisible(WebView view,String url){if(!navigationFailed&&isAllowedMainUrl(url)&&!(isElectricityQuery()&&isElectricityRechargePage(url)))view.setVisibility(View.VISIBLE);}
            @Override public void onPageFinished(WebView view,String url) {
                if(url==null||!url.equals(view.getUrl()))return;
                boolean authPage=!navigationFailed&&SchoolCatalog.isSchoolUrl(url)
                    &&SessionPolicy.isAuthHost(Uri.parse(url).getHost());
                if(!navigationFailed&&SchoolCatalog.isSchoolUrl(url))
                    status.setText(autoSync?currentSyncTask():authPage?"请登录学校账号，完成后会回到当前服务":"electricity".equals(service)?"学校电费页面":"校方页面 · "+safeHost(url));
                if(!navigationFailed&&"card".equals(service)&&SchoolCatalog.isCardPaymentGateway(url))status.setText("支付宝支付页面 · 请在支付应用中核对并确认");
                if(cardResetAfterPay&&!navigationFailed&&SchoolCatalog.isSchoolUrl(url)&&"ecard.sit.edu.cn".equals(Uri.parse(url).getHost())){
                    cardResetAfterPay=false;view.clearHistory();status.setText("已返回学校服务 · 请核对充值记录");
                }
                CookieManager.getInstance().flush();
                if(!navigationFailed&&isElectricityQuery()&&!electricitySsoAttempted
                    &&SchoolCatalog.isEcardPortalLogin(url)&&isCurrentSession()){
                    electricitySsoAttempted=true;
                    portalEntryPending=true;
                    view.loadUrl(SchoolCatalog.CARD_ENTRY);
                    return;
                }
                if (!navigationFailed && portalEntryPending && SchoolCatalog.isEcardPortal(url)
                        && !SchoolCatalog.isEcardPortalLogin(url) && isCurrentSession()) {
                    portalEntryPending = false;
                    String destination = SchoolCatalog.url(service,postgraduate);
                    if (!destination.equals(url)) {
                        view.loadUrl(destination,java.util.Collections.singletonMap("Cache-Control","no-cache"));
                        return;
                    }
                }
                if(secondStage>0){if(!navigationFailed)advanceBackgroundSecond(url);return;}
                if(!navigationFailed&&SchoolCatalog.isEcardPortalLogin(url)&&
                        ("code".equals(service)||"electricity".equals(service))) {
                    status.setText("一卡通会话未能建立 · 请重新打开学校服务");
                }
                if(!navigationFailed&&"card".equals(service))startCardWatch();
                if(!navigationFailed&&"electricity".equals(service)){
                    updateElectricityPage(view,url);
                    simplifyElectricity(url,pageVersion);
                }
                if(!navigationFailed&&timetableScript!=null&&SchoolCatalog.isAcademicUrl(url)&&!url.toLowerCase(Locale.ROOT).contains("login"))
                    view.evaluateJavascript(timetableScript,null);
                if(!autoSync&&!navigationFailed){
                    if(authPage)autoFillManualLogin();
                    else paymentReady="code".equals(service)&&SchoolCatalog.url("code",postgraduate).equals(url);
                }
                if(autoSync&&!navigationFailed){
                    if(!SessionPolicy.isLoginUrl(url))hideSchool();
                    // 用户在学校页面完成密码/验证码并跳转回来后，继续原来的同步。
                    if(waitingForUser&&!SessionPolicy.isLoginUrl(url)){waitingForUser=false;autoStopped=false;hideSchool();}
                    else if(waitingForUser&&authPage)observeLoginError();
                    if(!autoStopped)advanceAuto(pageVersion);
                }
                // 「手动导入」先打开课表页时，页面加载完再自动接着读一次，用户只需点一次。
                if(!navigationFailed&&manualAfterNav)continueManualImport(url);
            }
            @Override public void onReceivedSslError(WebView view,SslErrorHandler handler,SslError error) {
                if("electricity".equals(service)){handler.cancel();showElectricityError(view,"无法验证学校网站证书，请返回后重试");return;}
                cardGatewayAllowed=false;navigationFailed=true; handler.cancel(); stopForServerError("无法验证学校网站证书 · 登录状态未改变");
                new AlertDialog.Builder(SchoolWebActivity.this).setTitle("无法验证学校网站证书")
                    .setMessage("连接已停止。请检查手机日期、网络，或稍后重试。").setPositiveButton("知道了",null).show();
            }
            @Override public void onReceivedError(WebView view,WebResourceRequest request,WebResourceError error) {
                if(request.isForMainFrame()&&"electricity".equals(service)){
                    showElectricityError(view,"学校电费页面加载失败，请检查网络后重试");
                    return;
                }
                if(request.isForMainFrame()) { navigationFailed=true; stopForServerError("连接学校失败 · 登录状态未改变，可返回重试"); }
            }
            @Override public void onReceivedHttpError(WebView view,WebResourceRequest request,WebResourceResponse response) {
                if(!request.isForMainFrame())return;
                navigationFailed=true;
                int code=response.getStatusCode();
                if("electricity".equals(service)&&!SchoolCatalog.isCardPaymentGateway(request.getUrl().toString())){
                    if((code==401||code==403)&&isCurrentSession())recoverElectricitySession(view);
                    else showElectricityError(view,"学校电费页面暂不可用，请稍后重试");
                    return;
                }
                if(usesCampusPayment()&&SchoolCatalog.isCardPaymentGateway(request.getUrl().toString())){cardGatewayAllowed=false;stopForServerError("支付宝页面未能加载 · 请先核对学校充值记录，不要重复提交");return;}
                SessionPolicy.Action action=SessionPolicy.action(SessionPolicy.signalForHttp(code),autoSync);
                if("card".equals(service)&&action==SessionPolicy.Action.REAUTH){offerCardRestart(pageVersion);return;}
                if(action==SessionPolicy.Action.REAUTH){requestReauth("学校要求重新登录，请完成验证");return;}
                if(action==SessionPolicy.Action.WAIT_FOR_USER){
                    autoStopped=true;revealSchool();status.setText("学校要求重新登录，请在本页完成验证");
                    return;
                }
                stopForServerError(code==403
                    ?"学校拒绝访问（403）· 可能是权限不足，登录状态未清除"
                    :"学校返回 "+code+" · 登录状态未改变，可稍后重试");
            }
        });
        web.setDownloadListener((url,userAgent,disposition,mimeType,length)->confirmExternal(url));
        if(autoSync){
            String owner=(postgraduate?"pg:":"ug:")+pendingUsername;
            android.content.SharedPreferences accountPrefs=getSharedPreferences("school_session",MODE_PRIVATE);
            Runnable load=()->{if(web==null||isFinishing()||isDestroyed())return;accountPrefs.edit().putString("owner",owner).apply();web.loadUrl(postgraduate?SchoolCatalog.PG_HOME:SchoolCatalog.UG_SSO);};
            String previousOwner=accountPrefs.getString("owner","");
            boolean clear=SessionPolicy.shouldClearCookies(getIntent().getBooleanExtra("clearSession",false),previousOwner,owner);
            getIntent().removeExtra("clearSession");
            if(clear){
                // 清理完成前不记录新所有者，进程中断后必须重新清理旧 Cookie。
                accountPrefs.edit().remove("owner").commit();
                CookieManager.getInstance().removeAllCookies(done->{
                    if(web==null||isFinishing()||isDestroyed())return;
                    if(authFlowId!=SchoolSession.currentReauthId())return;
                    CookieManager.getInstance().flush();
                    android.webkit.WebStorage.getInstance().deleteAllData();
                    load.run();
                });
            }else load.run();
        }else if(isElectricityQuery()){
            web.loadUrl(SchoolCatalog.ELECTRICITY);
            autoHandler.postDelayed(()->{
                if(!isFinishing()&&web!=null&&pageVersion==0)
                    returnElectricityError("学校电费页面未响应，请稍后重试");
            },25000);
        }else if("code".equals(service)||"electricity".equals(service)){
            portalEntryPending=true;
            web.loadUrl(SchoolCatalog.CARD_ENTRY);
        }
        else web.loadUrl("auth".equals(service)?SchoolCatalog.AUTH:SchoolCatalog.url(service,postgraduate));
    }
    private String readAsset(String name){try(java.io.InputStream in=getAssets().open(name)){java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toString("UTF-8");}catch(Exception e){return "";}}
    private String assetOrNull(String name){String value=readAsset(name);return value.isEmpty()?null:value;}
    private boolean isElectricityQuery(){
        return "electricity".equals(service)&&!getIntent().getBooleanExtra("electricityRecharge",false);
    }
    private boolean choosesElectricityRoom(){
        return getIntent().getBooleanExtra("electricityChoose",false);
    }
    private boolean isElectricityRechargePage(String url){
        if(!SchoolCatalog.isEcardPortal(url))return false;
        String path=Uri.parse(url).getPath();
        return "/epeortal/pages/h5/elecCharge".equals(path)||"/epeortal/pages/h5/elecCharge/".equals(path);
    }
    private void updateElectricityPage(WebView view,String url){
        if(navigationFailed||!"electricity".equals(service)||!SchoolCatalog.isSchoolUrl(url)
            ||!"ecard.sit.edu.cn".equals(Uri.parse(url).getHost()))return;
        final int version=pageVersion;
        view.evaluateJavascript(readAsset("electricity-session.js"),value->{
            if(view!=web||isFinishing()||version!=pageVersion||!url.equals(view.getUrl())||!isCurrentSession())return;
            if("expired".equals(unquote(value))){recoverElectricitySession(view);return;}
            renderElectricityPage(view,url);
        });
    }
    private void recoverElectricitySession(WebView view){
        electricityRead++;
        electricityMatch=null;
        if(electricitySsoAttempted){
            showElectricityError(view,"学校电费页面暂未授权，请返回后重新登录");
            return;
        }
        electricitySsoAttempted=true;
        portalEntryPending=true;
        status.setText("学校会话已失效，正在重新验证…");
        view.loadUrl(SchoolCatalog.CARD_ENTRY);
    }
    private void renderElectricityPage(WebView view,String url){
        if(navigationFailed||!"electricity".equals(service)||!SchoolCatalog.isEcardPortal(url))return;
        boolean rechargePage=isElectricityRechargePage(url);
        localizeElectricityRecharge(view,url);
        if(hasRequestedElectricityRoom()&&electricityMatch==null){
            int request=++electricityRead;
            status.setText("正在匹配楼栋和寝室号…");
            matchElectricityRoom(view,url,request,0);
            return;
        }
        if(!isElectricityQuery())return;

        int request=++electricityRead;
        electricityRoom=null;
        if(confirmElectricityRoom!=null)confirmElectricityRoom.setVisibility(View.GONE);
        if(!rechargePage){
            view.setVisibility(View.VISIBLE);
            if("/epeortal/pages/h5/elecQuery".equals(Uri.parse(url).getPath())){
                if(choosesElectricityRoom()){
                    status.setText("请在学校页面选择楼栋、楼层和房间");
                }else{
                    view.setVisibility(View.INVISIBLE);
                    status.setText("正在读取学校电费余额…");
                    autoHandler.postDelayed(()->{
                        if(electricityRead==request&&url.equals(view.getUrl())&&!isFinishing())
                            returnElectricityError("学校尚未打开已选寝室，请先点“选择宿舍”");
                    },12000);
                }
            }
            return;
        }
        view.setVisibility(View.INVISIBLE);
        status.setText("正在读取学校电费余额…");
        String script=readAsset("electricity-portal-balance.js");
        pollPortalElectricity(view,url,script,request,0);
    }
    private boolean hasRequestedElectricityRoom(){
        String building=getIntent().getStringExtra("electricityBuilding");
        String room=getIntent().getStringExtra("electricityRoomNumber");
        return building!=null&&building.matches("[0-9]{1,4}")&&room!=null&&room.matches("[0-9]{1,8}");
    }
    private void matchElectricityRoom(WebView view,String url,int request,int attempt){
        if(view!=web||isFinishing()||request!=electricityRead||!isCurrentSession()||!url.equals(view.getUrl()))return;
        String path=Uri.parse(url).getPath();
        if(!isElectricityRechargePage(url)&&!"/epeortal/pages/h5/elecQuery".equals(path))return;
        if(attempt>=225){returnElectricityError("匹配寝室超时，请稍后重试");return;}
        try{
            org.json.JSONObject plan=new org.json.JSONObject()
                .put("building",getIntent().getStringExtra("electricityBuilding"))
                .put("room",getIntent().getStringExtra("electricityRoomNumber"))
                .put("choose",choosesElectricityRoom())
                .put("expectedRoom",getIntent().getStringExtra("electricityExpectedRoom"))
                .put("expectedBuilding",getIntent().getStringExtra("electricityExpectedBuilding"));
            String script=readAsset("electricity-room-match.js");
            if(script.isEmpty()){returnElectricityError("寝室匹配组件缺失，请重新安装");return;}
            view.evaluateJavascript(script.replace("__ELECTRICITY_ROOM_MATCH__",plan.toString()),value->{
                if(view!=web||isFinishing()||request!=electricityRead||!isCurrentSession()||!url.equals(view.getUrl()))return;
                try{
                    org.json.JSONObject result=new org.json.JSONObject(unquote(value));
                    String state=result.optString("status");
                    if("failed".equals(state)){
                        String reason=result.optString("reason");
                        // History can expose the new URL before JavaScript switches documents.
                        // The adapter has made no changes on an unexpected origin/path; wait for commit.
                        if("page".equals(reason)){
                            autoHandler.postDelayed(()->matchElectricityRoom(view,url,request,attempt+1),400);
                            return;
                        }
                        returnElectricityError("different-room".equals(reason)?"学校绑定的寝室与已保存的不同，请重新输入寝室后查询"
                            :"ambiguous".equals(reason)?"学校返回多个同名选项，未选择寝室，请联系一卡通中心核对"
                            :"timeout".equals(reason)?"学校寝室选项加载超时，请稍后重试"
                            :"未找到对应的寝室，请检查楼栋和寝室号；学校选项可能已变化");
                        return;
                    }
                    if("reused".equals(state)){
                        electricityMatch=result.getJSONObject("room");
                        updateElectricityPage(view,url);
                        return;
                    }
                    if("matched".equals(state)){
                        electricityMatch=result.getJSONObject("room");
                        status.setText("寝室已匹配，请在学校提示中确认，取消后可返回");
                        view.evaluateJavascript("window.__xinxinDormMatch.submit()",submitted->{
                            if(view!=web||isFinishing()||request!=electricityRead||!isCurrentSession())return;
                            if(!"submitted".equals(unquote(submitted)))returnElectricityError("学校寝室选项已变化，请重新查询");
                        });
                        return;
                    }
                }catch(Exception ignored){}
                autoHandler.postDelayed(()->matchElectricityRoom(view,url,request,attempt+1),400);
            });
        }catch(Exception ignored){returnElectricityError("寝室编号无法识别，请重新输入");}
    }
    private void pollPortalElectricity(WebView view,String url,String script,int request,int attempt){
        if(isFinishing()||view!=web||request!=electricityRead
            ||electricityStore==null||!electricityStore.isCurrent()||!isCurrentSession())return;
        if(script.isEmpty()||attempt>=30){
            if(choosesElectricityRoom()&&view.getVisibility()==View.VISIBLE)
                status.setText("当前宿舍电费余额未读取成功，可重新选择");
            else returnElectricityError("未读取到学校电费余额，请重新选择宿舍后再试");
            return;
        }
        // A same-document history callback can arrive before WebView exposes the new URL.
        if(!url.equals(view.getUrl())){
            autoHandler.postDelayed(()->pollPortalElectricity(view,url,script,request,attempt+1),400);
            return;
        }
        String mode=choosesElectricityRoom()?"true":"false";
        view.evaluateJavascript(script.replace("__ELECTRICITY_CHOOSE__",mode),value->{
            if(isFinishing()||view!=web||request!=electricityRead
                ||!electricityStore.isCurrent()||!isCurrentSession())return;
            if(!url.equals(view.getUrl())){
                autoHandler.postDelayed(()->pollPortalElectricity(view,url,script,request,attempt+1),400);
                return;
            }
            String payload=unquote(value);
            if(choosesElectricityRoom()&&!hasRequestedElectricityRoom()&&!payload.isEmpty()){
                view.setVisibility(View.VISIBLE);
                status.setText("可在下方重新选择，或使用当前宿舍");
            }
            try{
                electricityRoom=new org.json.JSONObject(payload);
                if(choosesElectricityRoom()&&!hasRequestedElectricityRoom())confirmElectricityRoom.setVisibility(View.VISIBLE);
                else savePortalElectricity(electricityRoom);
            }catch(org.json.JSONException pending){
                autoHandler.postDelayed(()->pollPortalElectricity(view,url,script,request,attempt+1),400);
            }
        });
    }
    private void savePortalElectricity(org.json.JSONObject room){
        if(room==null||electricityStore==null||!electricityStore.isCurrent()||!isCurrentSession()
            ||web==null||!isElectricityRechargePage(web.getUrl()))return;
        try{
            if(hasRequestedElectricityRoom()){
                if(electricityMatch==null||!electricityMatch.getString("roomId").equals(room.optString("roomId"))
                    ||!electricityMatch.getString("buildingId").equals(room.optString("buildingId")))
                    throw new IllegalStateException("学校返回的寝室与输入不一致，本次结果未保存");
                room.put("buildingNumber",electricityMatch.getString("buildingNumber"))
                    .put("roomNumber",electricityMatch.getString("roomNumber"))
                     .put("selection",electricityMatch.optJSONArray("selection"));
            }
            electricityStore.savePortalBalance(room,choosesElectricityRoom());
            setResult(RESULT_OK);
            leaveSchool();
        }catch(Exception failure){
            returnElectricityError(failure.getMessage());
        }
    }
    private void returnElectricityError(String message){
        setResult(RESULT_CANCELED,new Intent().putExtra("electricityError",message));
        leaveSchool();
    }
    private boolean usesCampusPayment(){
        return "card".equals(service)||("electricity".equals(service)&&!isElectricityQuery());
    }
    private boolean isAllowedMainUrl(String url){
        return SchoolCatalog.isSchoolUrl(url)||(usesCampusPayment()&&cardGatewayAllowed&&isCurrentSession()&&SchoolCatalog.isCardPaymentGateway(url));
    }
    private boolean isPaymentSource(){
        return web!=null&&isAllowedMainUrl(web.getUrl());
    }
    private void stopCardWatch(){cardWatchId++;if(cardPoll!=null)autoHandler.removeCallbacks(cardPoll);cardPoll=null;}
    private void startCardWatch(){
        stopCardWatch();
        if(!"card".equals(service)||!cardForeground||cardExpired||web==null||!isCurrentSession())return;
        final int version=pageVersion,watch=cardWatchId;
        if(!"ecard.sit.edu.cn".equals(Uri.parse(web.getUrl()==null?"":web.getUrl()).getHost()))return;
        final String script=readAsset("card-session.js");
        if(script.isEmpty())return;
        cardPoll=()->{
            if(web==null||!cardForeground||cardExpired||watch!=cardWatchId||version!=pageVersion||!isCurrentSession()||!SchoolCatalog.isSchoolUrl(web.getUrl()))return;
            web.evaluateJavascript(script,result->{
                if(web==null||!cardForeground||watch!=cardWatchId||version!=pageVersion||!isCurrentSession())return;
                if("expired".equals(unquote(result))){offerCardRestart(version);return;}
                if(cardPoll!=null)autoHandler.postDelayed(cardPoll,1500);
            });
        };
        autoHandler.post(cardPoll);
    }
    private void offerCardRestart(int version){
        if(web==null||isFinishing()||isDestroyed()||version!=pageVersion||cardExpired||!isCurrentSession())return;
        cardExpired=true;stopCardWatch();
        status.setText("校园卡登录已过期 · 请重新打开正式入口");
        new AlertDialog.Builder(this).setTitle("重新打开校园卡？")
            .setMessage("学校提示登录已过期。重新打开后请自行核对充值记录；本应用不会重新提交充值或付款。")
            .setNegativeButton("暂不",null).setPositiveButton("重新打开",(d,w)->{
                if(web!=null&&version==pageVersion&&isCurrentSession())web.loadUrl(SchoolCatalog.CARD_ENTRY);
            }).show();
    }
    private static boolean isPaymentLink(String url){
        Intent intent=externalIntent(url);
        return intent!=null&&intent.getPackage()!=null;
    }
    /** Rebuild from data only: never forward intent extras, components or fallback URLs from a web page. */
    private static Intent externalIntent(String url){
        try{
            Uri uri=Uri.parse(url);String claimedPackage=null;
            if("intent".equalsIgnoreCase(uri.getScheme())){
                Intent parsed=Intent.parseUri(url,Intent.URI_INTENT_SCHEME);
                uri=parsed.getData();claimedPackage=parsed.getPackage();
                if(uri==null)return null;
            }
            String scheme=uri.getScheme()==null?"":uri.getScheme().toLowerCase(Locale.ROOT);
            String target="weixin".equals(scheme)?"com.tencent.mm":("alipay".equals(scheme)||"alipays".equals(scheme))?"com.eg.android.AlipayGphone":null;
            if(claimedPackage!=null&&!claimedPackage.equals(target))return null;
            if(target==null&&(!"https".equals(scheme)||"intent".equalsIgnoreCase(Uri.parse(url).getScheme())))return null;
            if(uri.getHost()==null||uri.getUserInfo()!=null)return null;
            Intent out=new Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE);
            if(target!=null)out.setPackage(target);
            return out;
        }catch(Exception ignored){return null;}
    }
    private void localizeElectricityRecharge(WebView view,String url){
        if(navigationFailed||!"electricity".equals(service)||!SchoolCatalog.isEcardPortal(url))return;
        if(!isElectricityRechargePage(url)&&!"/epeortal/pages/h5/elecQuery".equals(Uri.parse(url).getPath()))return;
        String script=assetOrNull("electricity-recharge-zh.js");
        if(script!=null)view.evaluateJavascript(script,null);
    }
    private void simplifyElectricity(String url,int version){
        Uri page=Uri.parse(url);
        if(!"https".equals(page.getScheme())||!"ecard.sit.edu.cn".equals(page.getHost())||!"/epay/h5/payele".equals(page.getPath()))return;
        String script=assetOrNull("electricity-prefill.js");
        if(script!=null)web.evaluateJavascript(script,result->electricityProgress(version,0));
    }
    private void electricityProgress(int version,int attempt){
        if(web==null||isFinishing()||version!=pageVersion)return;
        web.evaluateJavascript("window.__xinxinElectricity&&window.__xinxinElectricity.status",result->{
            if(web==null||isFinishing()||version!=pageVersion)return;
            String state=unquote(result);
            if("complete".equals(state)){
                status.setText("奉贤校区 · 住宿区 · 请选择楼栋、楼层和房间");
                restoreElectricityRoom(version);
            }
            else if("pending".equals(state)&&attempt<45)autoHandler.postDelayed(()->electricityProgress(version,attempt+1),500);
            else status.setText("校区未能自动填写，请在原表单中选择");
        });
    }
    /** Restore the user's saved selection once; amount entry and payment remain on the school page. */
    private void restoreElectricityRoom(int version){
        String raw=getIntent().getStringExtra("electricityRoom");
        if(electricityRoomRestored||raw==null||raw.isEmpty())return;
        electricityRoomRestored=true;getIntent().removeExtra("electricityRoom");
        try{
            org.json.JSONObject room=ElectricityParser.room(new org.json.JSONObject(raw));
            org.json.JSONObject plan=new org.json.JSONObject().put("action","restore").put("room",room);
            String adapter=readAsset("electricity-page.js");
            if(adapter.isEmpty())return;
            web.setEnabled(false);status.setText("正在载入已保存的寝室…");
            web.evaluateJavascript(adapter.replace("__ELECTRICITY_PLAN__",plan.toString()),ignored->waitElectricityRoom(version,0,room));
        }catch(Exception ignored){web.setEnabled(true);status.setText("请在学校页面选择寝室后继续充值");}
    }
    private void waitElectricityRoom(int version,int attempt,org.json.JSONObject room){
        if(web==null||isFinishing()||version!=pageVersion)return;
        web.evaluateJavascript("window.__xinxinElectricityPage?JSON.stringify(window.__xinxinElectricityPage):''",value->{
            if(web==null||isFinishing()||version!=pageVersion)return;
            try{
                org.json.JSONObject result=new org.json.JSONObject(unquote(value));
                if("pending".equals(result.optString("status"))&&attempt<115){autoHandler.postDelayed(()->waitElectricityRoom(version,attempt+1,room),500);return;}
                web.setEnabled(true);
                status.setText("complete".equals(result.optString("status"))?ElectricityParser.description(room)+" · 请核对金额后继续充值":"寝室未能自动恢复，请在学校页面重新选择");
            }catch(Exception ignored){web.setEnabled(true);status.setText("请在学校页面选择寝室后继续充值");}
        });
    }
    private void saveProfileName(org.json.JSONObject parsed){
        String owner=parsed.optString("studentOwner","");
        if(!owner.isEmpty()&&owner.equals(new SchoolAccount(this).username(postgraduate))&&!parsed.optString("studentName","").isEmpty())
            if(!new LocalProfile(this,postgraduate).saveName(parsed.optString("studentName")))Toast.makeText(this,"姓名暂未保存，可稍后重新同步",Toast.LENGTH_SHORT).show();
    }
    private String currentSyncTask(){
        if(sessionOnly)return "正在验证学校账号…";
        if(!authenticationAccepted)return "正在验证学校账号…";
        String stage=syncStage!=null?syncStage:academicService;
        return "exams".equals(stage)?"正在读取考试安排…":stage!=null?"正在读取学分绩点…":"正在读取课表…";
    }
    private void hideSchool(){if(syncOverlay!=null){syncOverlay.setVisibility(View.VISIBLE);web.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);}}
    private void revealSchool(){if(syncOverlay!=null){syncOverlay.setVisibility(View.GONE);web.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);}}
    /** 只有学校明确要求认证时才走这里；保留本机身份与 Cookie，单飞启动一次登录。 */
    private void requestReauth(String message){
        if(isFinishing())return;
        autoHandler.removeCallbacksAndMessages(null);
        if(web!=null)web.stopLoading();
        if(autoSync){
            // 当前页面本来就在认证流程中，不能再启动自己并被单飞锁直接关闭。
            // 仅允许一次学校 SSO 恢复；再次失败留在页面，避免认证重定向循环。
            if(sessionRecoveryAttempts++==0&&isCurrentSession()){
                autoStopped=false;waitingForUser=false;autoQueryStarted=false;navigationFailed=false;
                status.setText("正在恢复学校登录状态…");
                web.loadUrl(postgraduate?SchoolCatalog.PG_HOME:SchoolCatalog.UG_SSO);
            }else stopForServerError(message+" · 自动恢复未成功，请返回后重试");
            return;
        }
        autoStopped=true;waitingForUser=false;pendingPassword="";
        AppSession.reauth(this,returnService,message);
    }
    /** 网络、证书、权限和服务端错误：停下自动流程，但不清登录态。 */
    private void stopForServerError(String message){
        if(syncAll&&authenticationAccepted&&!secondSyncStarted){skipSyncStage(message);return;}
        autoStopped=true;waitingForUser=false;autoHandler.removeCallbacksAndMessages(null);
        if(!autoSync)revealSchool();resetImportButton();status.setText(message);
    }
    /** 需要用户在学校页面完成密码/验证码：停在原页面，不重载、不重复提交。 */
    private void waitForUser(String message){
        autoStopped=true;waitingForUser=true;autoHandler.removeCallbacksAndMessages(null);
        revealSchool();resetImportButton();status.setText(message);
    }
    /** 验证码辅助开关；默认开启，可在学校页面「更多 → 验证码辅助」关闭。 */
    private boolean captchaAuto(){return getSharedPreferences("school_profile",0).getBoolean("autoCaptcha",true);}
    private boolean captchaEnlarged(){return getSharedPreferences("school_profile",0).getBoolean("captchaDialog",true);}
    /** 自动同步时状态栏是隐藏的，识别结果只能靠 Toast 让用户看见，也方便现场排查。 */
    private void captchaToast(String message){if(captchaAuto()||captchaEnlarged())Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
    /**
     * 两处 challenge 的唯一入口。
     *
     * <p>熔断规则：识别结果不可用（长度≠4、含非 [0-9A-Za-z]、置信度低）时<b>不提交</b>，
     * 直接落回人工；自动尝试最多 {@link #CAPTCHA_ATTEMPTS} 次，此后不再猜。
     * 学校的失败计数由登录接口维护，所以这里宁可不猜也不循环。
     */
    private void handleChallenge(boolean automatic){
        if(!isCaptchaPage(pageVersion)||captchaBusyVersion==pageVersion)return;
        if(!captchaAuto()&&!captchaEnlarged()){
            if(automatic){autoLoginAttempts++;waitForUser("请完成学校验证码，完成后会自动继续");}
            else status.setText("请完成学校验证码，完成后会回到当前服务");
            return;
        }
        status.setText(captchaAuto()&&autoCaptchaAttempts<CAPTCHA_ATTEMPTS?"正在本机识别验证码…":"请填写验证码");
        captchaBusyVersion=pageVersion;
        readCaptchaImage(automatic,pageVersion,0);
    }
    private boolean isCaptchaPage(int version){
        return !captchaDestroyed&&web!=null&&!isFinishing()&&!navigationFailed
            &&version==pageVersion&&isCurrentSession()&&SessionPolicy.isLoginUrl(web.getUrl());
    }
    /**
     * 学校那张验证码图在 document.ready 之后才异步加载，第一次读窗口变量经常还是空的。
     * 之前一次取空就直接转人工、而转人工会把自动流程停掉，于是看起来「完全不会自动填」。
     * 这里等最多约 2 秒（{@link #CAPTCHA_IMAGE_RETRIES} × {@link #CAPTCHA_IMAGE_DELAY}），
     * JS 侧在图片 load 完成后会把数据写进同一个窗口变量。
     */
    private void readCaptchaImage(boolean automatic,int version,int attempt){
        if(!isCaptchaPage(version))return;
        web.evaluateJavascript("window.__xinxinCaptchaImage||''",value->{
            if(!isCaptchaPage(version))return;
            captchaImage=unquote(value);
            if(captchaImage.isEmpty()){
                if(attempt<CAPTCHA_IMAGE_RETRIES){
                    autoHandler.postDelayed(()->readCaptchaImage(automatic,version,attempt+1),CAPTCHA_IMAGE_DELAY);
                    return;
                }
                log("captcha-image-empty");
                captchaToast("没能读取学校验证码图片，请手动输入");
                if(captchaEnlarged())showCaptchaDialog(automatic);else fallbackChallenge(automatic,true);
                return;
            }
            if(captchaAuto()&&autoCaptchaAttempts<CAPTCHA_ATTEMPTS&&recognizeCaptcha(automatic,version))return;
            if(captchaEnlarged())showCaptchaDialog(automatic);else fallbackChallenge(automatic,true);
        });
    }
    /** @param silent true 时不提示，用于「本来就已经交给用户」的收尾。 */
    private void fallbackChallenge(boolean automatic,boolean silent){
        captchaBusyVersion=-1;
        if(!silent)captchaToast("请手动输入学校验证码");
        if(automatic){autoLoginAttempts++;waitForUser("请完成学校验证码，完成后会自动继续");}
        else{
            // 手动浏览路径只注入一次，转人工后允许下一个页面周期再试一次。
            manualLoginSubmitted=false;
            status.setText("请完成学校验证码，完成后会回到当前服务");
        }
    }
    /**
     * 在工作线程里载入模型并推理：13 MB 模型首次落盘 + 单张推理不能压在主线程上。
     * 返回 true 表示已经接管流程，调用方不要再落回人工。
     */
    private boolean recognizeCaptcha(boolean automatic,int version){
        final byte[] image=decodeCaptchaImage(captchaImage);
        if(image==null)return false;
        captchaWorker.execute(()->{
            String solved=null;
            String failure="";
            try{
                if(captchaSolver==null&&!captchaSolverFailed){
                    // Throwable 而不是 Exception：缺 .so 之类是 LinkageError，
                    // 后台线程上漏出去会把整个进程带崩，这里一律降级成人工输入。
                    try{captchaSolver=CaptchaSolver.load(this);}
                    catch(Throwable e){captchaSolverFailed=true;failure="模型载入失败 "+e.getClass().getSimpleName();log("captcha-load-failed "+e.getClass().getSimpleName());}
                }
                if(captchaSolver!=null){
                    CaptchaSolver.Result result=captchaSolver.inspect(image);
                    if(result!=null&&result.usable)solved=result.text;
                    else failure=result==null?"图片解码失败":"识别结果不可用";
                    log("captcha "+(result!=null&&result.usable?"usable":"dropped"));
                }
            }catch(Throwable e){failure="识别异常 "+e.getClass().getSimpleName();log("captcha-error "+e.getClass().getSimpleName());}
            final String text=solved;
            final String reason=failure;
            runOnUiThread(()->{
                if(!isCaptchaPage(version))return;
                if(text==null){
                    log("captcha-fallback "+reason);
                    captchaToast(reason.isEmpty()?"验证码识别失败，请手动输入":"验证码识别失败（"+reason+"），请手动输入");
                    if(captchaEnlarged())showCaptchaDialog(automatic);else fallbackChallenge(automatic,true);
                    return;
                }
                fillCaptcha(text,automatic,version);
            });
        });
        return true;
    }
    /** 第二次注入：走 set() + input/change 路径填入并点一次学校自己的提交按钮。 */
    private void fillCaptcha(String text,boolean automatic,int version){
        if(!isCaptchaPage(version))return;
        autoCaptchaAttempts++;
        if(captchaScript.isEmpty()){fallbackChallenge(automatic,false);return;}
        web.evaluateJavascript(captchaScript.replace("__CAPTCHA_TEXT__",org.json.JSONObject.quote(text)),result->{
            if(!isCaptchaPage(version))return;
            captchaBusyVersion=-1;
            String state=unquote(result);
            log("captcha-fill "+state);
            if("submitted".equals(state)){
                status.setText("已自动填写验证码，正在提交…");
                captchaToast("已填写验证码并提交");
                if(automatic)scheduleAuto(version);
                return;
            }
            captchaToast("验证码没能填进学校页面（"+state+"），请手动输入");
            fallbackChallenge(automatic,true);
        });
    }
    private byte[] decodeCaptchaImage(String dataUrl){
        try{
            int comma=dataUrl.indexOf(',');
            if(comma<0||!dataUrl.startsWith("data:image/"))return null;
            return android.util.Base64.decode(dataUrl.substring(comma+1),android.util.Base64.DEFAULT);
        }catch(IllegalArgumentException e){return null;}
    }
    /** 兜底：把验证码放大 3 倍在本机输入框里填，不依赖 OCR，也不需要联网。 */
    private void showCaptchaDialog(boolean automatic){
        if(!isCaptchaPage(pageVersion))return;
        byte[] bytes=decodeCaptchaImage(captchaImage);
        android.graphics.Bitmap bitmap=bytes==null?null:android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length);
        if(bitmap==null){fallbackChallenge(automatic,false);return;}
        final int version=pageVersion;
        LinearLayout column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);column.setPadding(dp(20),dp(10),dp(20),dp(2));
        ImageView preview=new ImageView(this);
        preview.setImageBitmap(android.graphics.Bitmap.createScaledBitmap(bitmap,bitmap.getWidth()*3,bitmap.getHeight()*3,false));
        preview.setAdjustViewBounds(true);preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setContentDescription("学校验证码");column.addView(preview);
        final EditText input=new EditText(this);
        input.setHint("输入验证码");input.setSingleLine(true);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(8)});
        column.addView(input);
        new AlertDialog.Builder(this).setTitle("输入验证码").setView(column)
            .setOnCancelListener(d->{if(isCaptchaPage(version))fallbackChallenge(automatic,false);})
            .setNegativeButton("取消",(d,w)->{if(isCaptchaPage(version))fallbackChallenge(automatic,false);})
            .setPositiveButton("提交",(d,w)->{
                String text=input.getText().toString().trim();
                if(!isCaptchaPage(version))return;
                if(!text.matches("[0-9A-Za-z]{1,8}")){fallbackChallenge(automatic,false);return;}
                fillCaptcha(text,automatic,version);
            }).show();
    }
    private void showCaptchaSettings(){
        LinearLayout column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);column.setPadding(dp(20),dp(8),dp(20),dp(4));
        final CheckBox automatic=new CheckBox(this);
        automatic.setText("本机识别验证码（离线）");automatic.setChecked(captchaAuto());
        final CheckBox enlarge=new CheckBox(this);
        enlarge.setText("验证码放大输入");enlarge.setChecked(captchaEnlarged());
        TextView note=CampusUi.text(this,"开启识别后，遇到验证码先用本机模型填一次并提交；识别不合法或连续 2 次失败就回到手动输入，不会反复猜。识别与放大都在本机完成，不新增任何网络请求。",11,CampusUi.MUTED);
        note.setLineSpacing(dp(2),1);note.setPadding(0,dp(6),0,0);
        column.addView(automatic);column.addView(enlarge);column.addView(note);
        new AlertDialog.Builder(this).setTitle("验证码辅助").setView(column).setNegativeButton("取消",null)
            .setNeutralButton("本机自检",(d,w)->runCaptchaSelfTest())
            .setPositiveButton("保存",(d,w)->{
                getSharedPreferences("school_profile",0).edit()
                    .putBoolean("autoCaptcha",automatic.isChecked())
                    .putBoolean("captchaDialog",enlarge.isChecked()).apply();
                status.setText("验证码设置已保存，下次遇到验证码生效");
            }).show();
    }
    private byte[] assetBytes(String name){
        try(java.io.InputStream in=getAssets().open(name)){
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream(Math.max(1024,in.available()));
            byte[] chunk=new byte[8192];int read;
            while((read=in.read(chunk))!=-1)out.write(chunk,0,read);
            return out.toByteArray();
        }catch(Exception e){return null;}
    }
    /**
     * 用随包的合成样本在设备上跑一遍完整流水线。
     * 这是方案 §7 V1 的自助版：不需要 adb，也不用真人验证码就能判断
     * 「模型和预处理在这台机器上到底能不能用」。
     */
    private void runCaptchaSelfTest(){
        if(captchaSelfTest)return;
        captchaSelfTest=true;
        Toast.makeText(this,"正在自检验证码识别…",Toast.LENGTH_SHORT).show();
        captchaWorker.execute(()->{
            int total=0,passed=0;String firstFailure="",reason="";
            try{
                String list=readAsset("ocr/selftest/expected.tsv");
                if(list.isEmpty())reason="找不到自检样本";
                CaptchaSolver solver=captchaSolver;
                if(solver==null&&reason.isEmpty()){
                    solver=CaptchaSolver.load(this);
                    captchaSolver=solver;
                }
                for(String line:list.split("\n")){
                    String row=line.trim();
                    if(row.isEmpty())continue;
                    String[] parts=row.split("\t");
                    if(parts.length<2)continue;
                    total++;
                    byte[] png=assetBytes("ocr/selftest/"+parts[0]);
                    CaptchaSolver.Result result=png==null?null:solver.inspect(png);
                    if(result!=null&&result.usable&&result.text.equalsIgnoreCase(parts[1]))passed++;
                    else if(firstFailure.isEmpty())firstFailure=parts[0]+" 期望 "+parts[1]+" 实际 "+(result==null?"解码失败":result.text+" @"+String.format(Locale.ROOT,"%.2f",result.confidence));
                }
            }catch(Throwable e){reason="异常 "+e.getClass().getSimpleName();}
            final int ok=passed,all=total;final String failed=firstFailure;final String extra=reason;
            runOnUiThread(()->{
                captchaSelfTest=false;
                if(captchaDestroyed||isFinishing())return;
                String message=all==0?"自检失败："+(extra.isEmpty()?"没有可用的自检样本":extra)
                    :ok==all?"验证码自检通过 "+ok+"/"+all+" · 本机识别可用"+("".equals(extra)?"":"（"+extra+"）")
                    :"验证码自检 "+ok+"/"+all+" · 首例失败："+failed+("".equals(extra)?"":"（"+extra+"）");
                Toast.makeText(this,message,Toast.LENGTH_LONG).show();
            });
        });
    }
    private void observeLoginError(){
        final int version=pageVersion;
        web.evaluateJavascript(loginScript.replace("__CREDENTIALS__","{}"),result->{
            if(web==null||isFinishing()||version!=pageVersion||!isCurrentSession())return;
            if("rejected".equals(unquote(result))){
                new SchoolAccount(this).forget(postgraduate);pendingPassword="";
                status.setText("学校未通过账号或密码，请在学校页面重新输入");
            }
        });
    }
    /**
     * 手动浏览学校服务时落到统一认证页：只在用户勾选过记住密码时填充一次。
     * 有验证码就停下等用户输入，不重复提交，也不把页面密码框当成会话失效。
     */
    private void autoFillManualLogin(){
        if(autoSync||loginScript.isEmpty())return;
        if(manualLoginSubmitted){observeLoginError();return;}
        org.json.JSONObject remembered=new SchoolAccount(this).remembered(postgraduate);
        if(remembered==null)return;
        manualLoginSubmitted=true;
        final int version=pageVersion;
        try{
            org.json.JSONObject credentials=new org.json.JSONObject()
                .put("username",remembered.optString("username"))
                .put("password",remembered.optString("password"))
                .put("submit",true);
            web.evaluateJavascript(loginScript.replace("__CREDENTIALS__",credentials.toString()),result->{
                if(web==null||isFinishing()||version!=pageVersion||!isCurrentSession())return;
                String state=unquote(result);
                if("challenge".equals(state))handleChallenge(false);
                else if("rejected".equals(state)){
                    new SchoolAccount(this).forget(postgraduate);
                    status.setText("保存的密码未通过，请在学校页面重新输入");
                }else if("submitted".equals(state)){
                    status.setText("正在验证学校账号…");
                    if(isElectricityQuery())autoHandler.postDelayed(()->{
                        if(web!=null&&!isFinishing()&&version==pageVersion&&isCurrentSession()
                            &&"正在验证学校账号…".contentEquals(status.getText()))
                            status.setText("学校验证尚未完成，请在页面继续，或返回稍后重试");
                    },8000);
                }else if("not-login".equals(state)||"needs-login".equals(state))manualLoginSubmitted=false;
            });
        }catch(Exception e){manualLoginSubmitted=false;}
    }
    /** 认证成功后的统一回跳：不再一律回课表/首页。 */
    private void resumeTarget(){
        SchoolSession.endReauth(this,authFlowId);
        SessionPolicy.Target target=SessionPolicy.target(returnService);
        Intent main=new Intent(this,MainActivity.class).putExtra("tab",target==SessionPolicy.Target.TIMETABLE||target==SessionPolicy.Target.MAIN?0:1)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Intent next;
        switch(target){
            case SECOND: next=new Intent(this,DektActivity.class);break;
            case SECOND_ACTIVITIES: next=new Intent(this,ActivitiesActivity.class);break;
            case CARD:
            case CODE:
                next=new Intent(this,SchoolWebActivity.class).putExtra("service",returnService).putExtra("postgraduate",postgraduate);break;
            case ELECTRICITY: next=new Intent(this,ElectricityActivity.class);break;
            case ACADEMIC:
                next=new Intent(this,AcademicActivity.class).putExtra("service",returnService).putExtra("postgraduate",postgraduate);break;
            case TIMETABLE:
            case MAIN:
            default: next=main;break;
        }
        if(next==main)startActivity(main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        else startActivities(new Intent[]{main,next});
        finish();
    }
    private void showElectricityError(WebView view,String message){
        navigationFailed=true;
        cardGatewayAllowed=false;
        view.setVisibility(View.INVISIBLE);
        view.stopLoading();
        status.setText(message);
    }
    private void leaveSchool(){
        if(!authenticationAccepted)SchoolSession.endReauth(this,authFlowId);
        if(!AppSession.valid(this)){finish();return;}
        retainPayment=paymentReady&&!navigationFailed;finish();
    }
    private void acceptAuthentication()throws Exception{
        if(!isCurrentSession())throw new IllegalStateException("账号已切换，已停止保存登录状态");
        if(authenticationAccepted)return;
        if(pendingUsername.trim().isEmpty())throw new IllegalArgumentException("学校未确认学号，请重新登录");
        // 从 Keystore 复用的密码不是“本次新输入的密码”：只更新学号，保留原密文。
        // 用户明确取消记住密码并重新输入时，才删除旧密文。
        String secret=SessionPolicy.secretToSave(passwordFromStore,pendingPassword);
        boolean remember=SessionPolicy.rememberToSave(passwordFromStore,rememberLogin,pendingPassword);
        new SchoolAccount(this).save(postgraduate,pendingUsername,secret,remember);
        AppSession.verified(this,postgraduate,pendingUsername);
        SchoolSession.endReauth(this,authFlowId);
        SchoolSession.markActive(this,returnService);
        authenticationAccepted=true;
        if ("timetable".equals(service) && !sessionOnly && !mainPreviewed) {
            mainPreviewed = true;
            pendingPassword = "";
            startActivity(new Intent(this, MainActivity.class).putExtra("tab", 0)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        }
    }
    private boolean isCurrentSession(){
        if(getSharedPreferences("school_profile",0).getBoolean("postgraduate",false)!=postgraduate)return false;
        if(!autoSync)return pendingUsername.equals(new SchoolAccount(this).username(postgraduate));
        if(!authenticationAccepted&&authFlowId!=SchoolSession.currentReauthId())return false;
        return ((postgraduate?"pg:":"ug:")+pendingUsername)
            .equals(getSharedPreferences("school_session",0).getString("owner",""));
    }
    private void enterApp(){pendingPassword="";autoStopped=true;if(mainPreviewed){finish();return;}startActivity(new Intent(this,MainActivity.class).putExtra("tab",0).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));finish();}
    /** 课表、成绩、考试完成后继续读第二课堂学分；失败不影响已保存数据。 */
    private void startSecondClassSync(){
        if(isFinishing()||isDestroyed()||secondSyncStarted)return;
        if(!syncAll||postgraduate){enterApp();return;}
        if(!AppSession.valid(this)||!isCurrentSession()){finish();return;}
        secondSyncStarted=true;
        status.setText("正在读取第二课堂学分…");
        startBackgroundSecond(1, SchoolCatalog.DEKT_SSO);
    }
    private void startBackgroundSecond(int stage,String target) {
        secondStage=stage;
        secondReading=false;
        secondOpened=false;
        autoHandler.postDelayed(()->{
            if(secondStage==stage&&!isFinishing())finishBackgroundSecond(false);
        },stage==1?45000:200000);
        web.loadUrl(target);
    }
    private void advanceBackgroundSecond(String url) {
        if(!isCurrentSession()){finish();return;}
        Uri page=Uri.parse(url);
        if(!SchoolCatalog.isSchoolUrl(url)||!"xg.sit.edu.cn".equals(page.getHost())||SessionPolicy.isLoginUrl(url)||secondReading)return;
        String path=page.getPath();
        if(secondStage==1&&!"/dektxf/xfqktj".equals(path)){
            if(!secondOpened){secondOpened=true;web.loadUrl(SchoolCatalog.DEKT_HOME);}
            return;
        }
        if(secondStage==2&&"/service/fwdt".equals(path)){
            web.evaluateJavascript(readAsset("dekt-enter.js"),null);
            return;
        }
        if(secondStage==2&&(path==null||!(path.equals("/apply-manage/xsrd")||path.startsWith("/apply-manage/xsrd/"))))return;
        String script=readAsset(secondStage==1?"dekt-extract.js":"dekt-records.js");
        if(script.isEmpty()){finishBackgroundSecond(false);return;}
        secondReading=true;
        web.evaluateJavascript(script,null);
        pollBackgroundSecond(secondStage,pageVersion);
    }
    private void pollBackgroundSecond(int stage,int version) {
        autoHandler.postDelayed(()->{
            if(web==null||isFinishing()||secondStage!=stage||version!=pageVersion||!isCurrentSession())return;
            String variable=stage==1?"window.__xinxinDekt":"window.__xinxinRecords";
            web.evaluateJavascript(variable+"?JSON.stringify("+variable+"):''",value->{
                if(web==null||isFinishing()||secondStage!=stage||version!=pageVersion||!isCurrentSession())return;
                try{
                    String raw=unquote(value);
                    if(raw.isEmpty()){pollBackgroundSecond(stage,version);return;}
                    org.json.JSONObject result=new org.json.JSONObject(raw);
                    String state=result.optString("status");
                    if("failed".equals(state)){finishBackgroundSecond(false);return;}
                    if(!"complete".equals(state)){pollBackgroundSecond(stage,version);return;}
                    if(stage==1)new DektStore(this).save(DektParser.parse(result));
                    else new DektRecordStore(this).save(DektRecordParser.parse(result));
                    MainActivity.refreshSyncedData();
                    finishBackgroundSecond(true);
                }catch(Exception e){finishBackgroundSecond(false);}
            });
        },650);
    }
    private void finishBackgroundSecond(boolean success) {
        if(!isCurrentSession()){finish();return;}
        syncIncomplete|=!success;
        if(secondStage==1){startBackgroundSecond(2,SchoolCatalog.DEKT_HALL);return;}
        secondStage=0;
        if(syncIncomplete)Toast.makeText(this,"部分学校数据未更新，已保留原数据",Toast.LENGTH_SHORT).show();
        enterApp();
    }
    private void stopAutomatic(String message){if(autoStopped)return;if(!authenticationAccepted){waitForUser(message);return;}if(syncAll){skipSyncStage(message);return;}autoStopped=true;resetImportButton();Toast.makeText(this,"登录成功，课表暂未同步："+message,Toast.LENGTH_LONG).show();enterApp();}
    private void skipSyncStage(String message){
        if(secondSyncStarted)return;
        if(!isCurrentSession()){finish();return;}
        syncIncomplete=true;autoStopped=true;autoHandler.removeCallbacksAndMessages(null);resetImportButton();hideSchool();
        if(syncStage==null)startAcademicStage("grades");else finishAcademicStage(syncStage,message);
    }
    /** 自动流程失败后不把用户踢回登录页：留在学校页面，把导入交回「手动导入」。 */
    private void offerManualImport(String message){
        if(isFinishing()||isDestroyed())return;
        if(syncAll&&authenticationAccepted){skipSyncStage(message);return;}
        if(mainPreviewed){Toast.makeText(this,message,Toast.LENGTH_LONG).show();enterApp();return;}
        if(autoSync&&academicService!=null&&authenticationAccepted){
            autoStopped=true;autoHandler.removeCallbacksAndMessages(null);resetImportButton();hideSchool();
            status.setText(message+"，原有数据已保留，请返回后重试");return;
        }
        boolean announce=!message.equals(manualHint);
        if(announce)manualHint=message;
        autoStopped=true;autoHandler.removeCallbacksAndMessages(null);manualMode=true;
        revealSchool();resetImportButton();
        log("manual-import-offer "+message+" "+(web==null?"":safeUrl(web.getUrl())));
        if(importButton!=null){importButton.setEnabled(true);importButton.setText("手动导入");importButton.setVisibility(View.VISIBLE);}
        status.setText(academicService!=null?message+" · 可在学校页面完成后重试":message+" · 请在学校页面打开“学生课表查询（按周次）”，再点右上角“手动导入”");
        if(announce)Toast.makeText(this,academicService!=null?message+"。可在学校页面完成后再试。":message+"。可在学校页面打开课表后点“手动导入”。",Toast.LENGTH_LONG).show();
    }
    /** 登录后若菜单里找不到课表入口，直接打开学校菜单本身给出的课表页（同源、无凭据）。 */
    private String navigateScript(){return navigationScript.replace("__TIMETABLE_ENTRY__",org.json.JSONObject.quote(postgraduate?"":SchoolCatalog.UG_KB_ENTRY));}
    private void scheduleAuto(int version){autoHandler.postDelayed(()->advanceAuto(version),750);}
    private void advanceAuto(int version){
        if(web==null||isFinishing()||autoStopped||navigationFailed||autoQueryStarted||version!=pageVersion)return;
        String url=web.getUrl();if(url==null||!SchoolCatalog.isSchoolUrl(url)){stopAutomatic("学校登录页面来源无法确认");return;}
        log("auto v="+version+" auto="+autoPolls+" login="+loginPolls+" menu="+menuPolls+" auth="+authenticationAccepted+" "+safeUrl(url));
        if(SessionPolicy.isLoginUrl(url)){if(++loginPolls>2400){offerManualImport("学校登录等待过久");return;}}
        else if(++autoPolls>240){offerManualImport("自动获取课表超时");return;}
        if(loginScript.isEmpty()||navigationScript.isEmpty()){stopAutomatic("同步组件无法读取，请重新安装应用");return;}
        org.json.JSONObject credentials=new org.json.JSONObject();
        try{if(!pendingPassword.isEmpty())credentials.put("username",pendingUsername).put("password",pendingPassword).put("submit",autoLoginAttempts==0);}catch(org.json.JSONException e){stopAutomatic("登录信息无效");return;}
        web.evaluateJavascript(loginScript.replace("__CREDENTIALS__",credentials.toString()),result->{
            if(web==null||autoStopped||version!=pageVersion)return;
            String state=unquote(result);
            log("login-state "+state);
            if("rejected".equals(state)){
                // 学校明确拒绝：清掉已保存的旧密码，改为让用户在学校页面重新输入，绝不反复重试。
                new SchoolAccount(this).forget(postgraduate);
                pendingPassword="";
                waitForUser("学校未通过账号或密码，请在学校页面重新输入");
                return;
            }
            if("submitted".equals(state)){if(autoLoginAttempts==0)autoLoginAttempts++;status.setText("正在验证学校账号…");if(loginPolls>8){revealSchool();status.setText("请完成学校验证码或登录提示，提交后将继续同步");}scheduleAuto(version);return;}
            if("challenge".equals(state)){handleChallenge(true);return;}
            if("needs-login".equals(state)){pendingPassword="";waitForUser("请在学校页面完成登录或验证码，完成后会自动继续");return;}
            if("blocked".equals(state)||"unsupported".equals(state)){
                if(authenticationAccepted)stopAutomatic("当前学校登录表单暂不支持自动验证，请稍后重试");
                else waitForUser("当前登录页需要手动完成，完成后会自动继续");
                return;
            }
            web.evaluateJavascript(sessionScript.replace("__EXPECTED_USER__",org.json.JSONObject.quote(pendingUsername)),proof->{
                if(isFinishing()||autoStopped||version!=pageVersion)return;
                log("session "+unquote(proof));
                if("verified".equals(unquote(proof))){try{acceptAuthentication();}catch(Exception e){waitForUser("登录状态无法保存，请重试");return;}}
                advanceNavigation(version,url);
            });
        });
    }
    private void advanceNavigation(int version,String url){
            // 非教务服务只需要建立统一认证会话，成功后回到用户原来要用的功能。
            if(sessionOnly){
                if(!authenticationAccepted){
                    // 本机身份与“已点击登录”都不是远程认证证据，只接受 school-session 的真实身份佐证。
                    if(SessionPolicy.isLoginUrl(url)){scheduleAuto(version);return;}
                    waitForUser("学校页面暂未确认当前账号，请完成认证或返回后重试");return;
                }
                resumeTarget();return;
            }
            // 成绩与考试数据由学校页面的查询接口给出，登录后不必再导航到任何页面。
            if(academicService!=null){
                // 还停在统一认证页时不要发请求：否则会抢在用户输验证码之前就报读取失败。
                if(SessionPolicy.isLoginUrl(url)){scheduleAuto(version);return;}
                autoQueryStarted=true;navErrors=0;hideSchool();status.setText(currentSyncTask());importAcademic(url);return;
            }
            // 本科生课表由学校手机版接口直接给出，接口在任意已登录页面都能用，
            // 不必先把 WebView 导航到课表页（学校页面被直接打开时会报“系统运行异常”）。
            if(timetableApiScript!=null&&!postgraduate){
                if(SessionPolicy.isLoginUrl(url)){scheduleAuto(version);return;}
                autoQueryStarted=true;navErrors=0;status.setText("正在读取学校课表…");importCurrentTimetable();return;
            }
            web.evaluateJavascript(navigateScript(),navResult->{
                if(web==null||autoStopped||version!=pageVersion)return;String nav=unquote(navResult);
                log("nav "+nav+" "+safeUrl(url));
                if("ready".equals(nav)){autoQueryStarted=true;status.setText("正在获取所选学期课程…");navErrors=0;importCurrentTimetable();return;}
                if(nav!=null&&nav.startsWith("error:")){if(++navErrors>=4){offerManualImport("自动打开课表页出错："+nav.substring(6));return;}}
                else navErrors=0;
                if("needs-login".equals(nav)){requestReauth("学校登录已失效，请重新验证");return;}
                if("not-academic".equals(nav)){scheduleAuto(version);return;}
                if(authenticationAccepted)menuPolls++;
                if(menuPolls==6){hideSchool();status.setText("正在读取课表…");}
                if(menuPolls>40){offerManualImport("已登录，但没能自动打开学校课表页");return;}
                // The PG adapter consumes only data already returned by a real school page.
                if(postgraduate&&timetableScript!=null){web.evaluateJavascript(timetableScript,data->{try{Object decoded=new JSONTokener(data).nextValue();org.json.JSONObject extraction=new org.json.JSONObject((String)decoded);TimetableParser.parse(extraction);autoQueryStarted=true;extractTimetable(url);}catch(Exception e){scheduleAuto(version);}});}
                else scheduleAuto(version);
            });
    }
    private String unquote(String result){try{Object value=new JSONTokener(result==null?"null":result).nextValue();return value instanceof String?(String)value:"";}catch(Exception e){return "";}}
    private void saveAutomaticTimetable(org.json.JSONObject parsed){
        try{
            if(parsed.optString("semester","").trim().isEmpty())throw new IllegalArgumentException("学校未返回明确的学期名称，请先选择学期");
            // A valid authenticated course response is a fallback school identity proof.
            acceptAuthentication();
            TimetableRepository repository=new TimetableRepository(this);org.json.JSONObject old=repository.findSemester(parsed.optString("semester"));
            if(old==null)old=new org.json.JSONObject();int maxWeek=20;org.json.JSONArray courses=parsed.getJSONArray("courses");for(int i=0;i<courses.length();i++)maxWeek=Math.max(maxWeek,courses.getJSONObject(i).getInt("endWeek"));
            String start=old.optString("startDate","");if(start.isEmpty())start=firstWeekMonday(parsed.optString("termStart",""));
            parsed.put("startDate",start).put("totalWeeks",Math.max(maxWeek,Math.max(old.optInt("totalWeeks",20),parsed.optInt("termWeeks",0))));
            for(String key:new String[]{"patches","periodTimes","viewMode","palette","wallpaper","visibleDays","reminderMinutes","deletedCourseIds","smartWeekend","showStatus","cardAlpha"})if(old.has(key))parsed.put(key,old.get(key));
            org.json.JSONArray previous=old.optJSONArray("courses"),deleted=old.optJSONArray("deletedCourseIds");java.util.Set<String> removed=new java.util.HashSet<>();if(deleted!=null)for(int i=0;i<deleted.length();i++)removed.add(deleted.optString(i));java.util.LinkedHashMap<String,org.json.JSONObject> merged=new java.util.LinkedHashMap<>();for(int i=0;i<courses.length();i++){org.json.JSONObject c=courses.getJSONObject(i);if(!removed.contains(c.optString("id")))merged.put(c.optString("id"),c);}if(previous!=null)for(int i=0;i<previous.length();i++){org.json.JSONObject c=previous.getJSONObject(i);if("manual".equals(c.optString("origin")))merged.put(c.optString("id"),c);}org.json.JSONArray complete=new org.json.JSONArray();for(org.json.JSONObject c:merged.values()){complete.put(c);maxWeek=Math.max(maxWeek,c.optInt("endWeek",1));}parsed.put("courses",complete).put("totalWeeks",Math.max(maxWeek,parsed.optInt("totalWeeks",20)));
            repository.save(parsed);saveProfileName(parsed);MainActivity.refreshSyncedData();org.json.JSONArray missing=parsed.optJSONArray("failedWeeks");
            if(syncAll){if(missing!=null&&missing.length()>0)syncIncomplete=true;startAcademicStage("grades");}
            else{Toast.makeText(this,missing==null||missing.length()==0?"登录成功，课表已同步":"课表已同步（第"+missing.join("、")+"周未抓取，请稍后重试）",Toast.LENGTH_LONG).show();enterApp();}
        }catch(Exception e){offerManualImport(e.getMessage()==null?"课表保存失败":e.getMessage());}
    }
    private String safeHost(String url) {
        String host=Uri.parse(url).getHost(); return host==null?"学校网站":host;
    }
    /** 日志只保留主机与路径，绝不写入 ticket、token 或查询串。 */
    private String safeUrl(String url) {
        if(url==null)return "school";
        try{Uri uri=Uri.parse(url);String path=uri.getPath()==null?"":uri.getPath();return (uri.getScheme()==null?"https":uri.getScheme())+"://"+(uri.getHost()==null?"school":uri.getHost())+path;}
        catch(Exception e){return "school";}
    }
    /** 学校周次表给出的第一周起始日，只有确实是周一时才自动填入开学日期。 */
    private static String firstWeekMonday(String date) {
        if(date==null||!date.matches("\\d{4}-\\d{2}-\\d{2}"))return "";
        try {
            SimpleDateFormat fmt=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT);fmt.setLenient(false);
            java.util.Calendar calendar=java.util.Calendar.getInstance();calendar.setTime(fmt.parse(date));
            return fmt.format(calendar.getTime()).equals(date)&&calendar.get(java.util.Calendar.DAY_OF_WEEK)==java.util.Calendar.MONDAY?date:"";
        } catch(Exception e) { return ""; }
    }
    /** 点一次就到位：不在课表页时先按学校地址打开课表页，页面加载完自动接着读取。 */
    private void manualImport(){
        autoStopped=true;autoHandler.removeCallbacksAndMessages(null);manualMode=true;manualPages=0;
        if(timetableApiScript!=null&&!postgraduate){importCurrentTimetable();return;}
        if(web==null||navigationScript.isEmpty()){importCurrentTimetable();return;}
        final String url=web.getUrl();
        if(url==null){importCurrentTimetable();return;}
        web.evaluateJavascript(navigateScript(),result->{
            if(web==null||isFinishing()||isDestroyed())return;
            String nav=unquote(result);log("manual-nav "+nav+" "+safeUrl(url));
            if("navigating".equals(nav)){manualAfterNav=true;status.setText("正在打开学校课表页…");if(importButton!=null)importButton.setEnabled(false);return;}
            importCurrentTimetable();
        });
    }
    /** 「手动导入」跳转后的续跑：确认真的到了课表页再读，避免在学校首页误读空表。 */
    private void continueManualImport(String url){
        if(importing){manualAfterNav=false;return;}
        if(navigationScript.isEmpty()){manualAfterNav=false;if(importButton!=null)importButton.setEnabled(true);importCurrentTimetable();return;}
        web.evaluateJavascript(navigateScript(),result->{
            if(web==null||isFinishing()||isDestroyed())return;
            String nav=unquote(result);log("manual-after-nav "+nav+" "+safeUrl(url));
            if("navigating".equals(nav)&&++manualPages<3){status.setText("正在打开学校课表页…");return;}
            manualAfterNav=false;if(importButton!=null)importButton.setEnabled(true);importCurrentTimetable();
        });
    }
    private void importCurrentTimetable() {
        final String url=web.getUrl();
        if(importing) return;
        if(timetableScript==null) { new AlertDialog.Builder(this).setMessage("导入组件无法读取，请重新安装最新版应用。").setPositiveButton("知道了",null).show(); return; }
        if(!SchoolCatalog.isAcademicUrl(url)||url.toLowerCase(Locale.ROOT).contains("login")) {
            new AlertDialog.Builder(this).setMessage("请先登录学校教务系统，打开自己的个人课表并选择学期。").setPositiveButton("知道了",null).show(); return;
        }
        importing=true; importButton.setEnabled(false); importButton.setText("识别中");
        // 学校课表页本身调用的接口返回权威 JSON，优先用它；接口不可用时退回读取已渲染的页面。
        if(timetableApiScript!=null&&!postgraduate&&(autoSync||manualMode)){startTimetableApi(url);return;}
        queryPageTimetable(url);
    }
    /** 逐周调用学校课表接口并按记录合并；未能启动时退回读取页面。 */
    private void startTimetableApi(final String url) {
        web.evaluateJavascript(timetableApiScript.replace("__TIMETABLE_API__",org.json.JSONObject.quote(SchoolCatalog.UG_KB_JSON)),result->{
            if(web==null||isFinishing()||isDestroyed())return;
            if("started".equals(unquote(result))){status.setText("正在读取学校课表数据…");log("api started "+safeUrl(url));waitForTimetableQuery(url,0);return;}
            log("api fallback "+unquote(result));queryPageTimetable(url);
        });
    }
    private void queryPageTimetable(final String url) {
        if(web==null||isFinishing()||isDestroyed())return;
        // Install capture first. A direct undergraduate query is used only on the real
        // timetable page with its selected year/term; otherwise use the rendered page.
        web.evaluateJavascript(timetableScript,ignored->{
            if(web==null||isFinishing()||isDestroyed())return;
            if(timetableQueryScript==null){extractTimetable(url);return;}
            web.evaluateJavascript(timetableQueryScript,result->{
                if(web==null||isFinishing()||isDestroyed())return;
                if("\"started\"".equals(result)) waitForTimetableQuery(url,0);
                else extractTimetable(url);
            });
        });
    }
    private void waitForTimetableQuery(String url,int attempt) {
        if(web==null||isFinishing()||isDestroyed())return;
        if(!url.equals(web.getUrl())){resetImportButton();showImportError("页面已跳转，请重新打开课表");return;}
        // 接口或页面都要逐周取回数据（最多约 20 周），等待预算按周数放宽到两分钟。
        web.evaluateJavascript("(function(){var q=window.__xinxinTimetableQuery;return JSON.stringify(q?{status:q.status,week:q.week||0,weeks:q.weeks||0,reason:q.reason||''}:{status:'failed'});})()",result->{
            if(web==null||isFinishing()||isDestroyed())return;
            String state="failed",reason="";int week=0,weeks=0;
            try{org.json.JSONObject progress=new org.json.JSONObject(unquote(result));state=progress.optString("status","failed");week=progress.optInt("week",0);weeks=progress.optInt("weeks",0);reason=progress.optString("reason","");}catch(Exception ignored){}
            String stamp=state+":"+week+"/"+weeks+(reason.isEmpty()?"":":"+reason);
            if(!stamp.equals(lastQueryState)){lastQueryState=stamp;log("query "+stamp+" attempt="+attempt);}
            if("pending".equals(state)&&attempt<240){
                if(weeks>1&&week>0)status.setText("课表读取进度 "+week+"/"+weeks+" 周…");
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->waitForTimetableQuery(url,attempt+1),500);
            }
            else if("complete".equals(state)) extractTimetable(url);
            else if("empty".equals(state)){resetImportButton();showImportError("学校返回的本学期课表是空的，请确认学年学期选择后重试");}
            else if("login".equals(reason)&&autoSync&&!authenticationAccepted){requestReauth("学校登录已失效，请重新验证");}
            else {resetImportButton();showImportError("学校课表查询未成功，请确认登录仍然有效并重新查询。没有使用之前学期的缓存结果。");}
        });
    }
    /** 登录已确认后直接调用学校的成绩/考试查询接口，不依赖菜单与页面渲染。 */
    private void importAcademic(String url) {
        importAcademic(url,academicService);
    }
    /** 自动同步时按阶段读取：先绩点（成绩），再考试安排。 */
    private void startAcademicStage(String stage) {
        if(isFinishing()||isDestroyed()||secondSyncStarted)return;
        syncStage=stage;
        hideSchool();
        if(web==null||academicScript==null){finishAcademicStage(stage,"读取组件不可用");return;}
        String url=web.getUrl();
        // 课表接口已经成功，说明当前 Cookie 有效；登录交接页（/sso/jziotlogin）也能同源调用教务接口。
        if(url==null||!SchoolCatalog.isAcademicUrl(url)){
            finishAcademicStage(stage,"学校页面尚未就绪");return;
        }
        status.setText("正在读取"+(("exams".equals(stage))?"考试安排":"学分绩点")+"…");
        importAcademic(url,stage);
    }
    private void finishAcademicStage(String stage,String message){
        if(!syncAll||secondSyncStarted)return;
        syncIncomplete=true;
        log("sync-stage "+stage+" failed="+message);
        if("grades".equals(stage)){startAcademicStage("exams");return;}
        startSecondClassSync();
    }
    private void importAcademic(String url,String target) {
        if(web==null||academicScript==null){if(syncAll)finishAcademicStage(target,"读取组件无法使用");else showImportError("读取组件无法使用，请重新安装应用");return;}
        String plan;
        try{
            org.json.JSONObject config=new org.json.JSONObject();
            config.put("service",SchoolCatalog.academicKind(target));
            config.put("endpoint",SchoolCatalog.academicEndpoint(target));
            config.put("gnmkdm",SchoolCatalog.academicGnmkdm(target));
            org.json.JSONObject term=termHint();
            if(term!=null)config.put("term",term);
            if(academicXnm.matches("\\d{4}")&&academicXqm.matches("\\d{1,2}"))
                config.put("explicitTerm",new org.json.JSONObject().put("xnm",academicXnm).put("xqm",academicXqm));
            config.put("allTerms",!"exams".equals(SchoolCatalog.academicKind(target))&&!config.has("explicitTerm"));
            plan=config.toString();
        }catch(org.json.JSONException e){if(syncAll)finishAcademicStage(target,"读取参数无法准备");else showImportError("读取参数无法准备");return;}
        web.evaluateJavascript(academicScript.replace("__ACADEMIC_PLAN__",org.json.JSONObject.quote(plan)),result->{
            if(web==null||isFinishing()||isDestroyed())return;
            if("started".equals(unquote(result))){log("academic started "+target+" "+safeUrl(url));status.setText("正在读取学校"+(("exams".equals(target))?"考试安排":"学分绩点")+"…");waitForAcademic(url,0,target);return;}
            log("academic start-failed "+target+" "+unquote(result));
            if(syncAll)finishAcademicStage(target,"学校数据读取没有启动");else showImportError("学校数据读取没有启动，请稍后重试");
        });
    }
    private void waitForAcademic(String url,int attempt,String target) {
        if(web==null||isFinishing()||isDestroyed())return;
        if(!url.equals(web.getUrl())){if(syncAll)finishAcademicStage(target,"页面已跳转");else showImportError("页面已跳转，请重新导入");return;}
        web.evaluateJavascript("(function(){var a=window.__xinxinAcademic;if(!a)return '';return JSON.stringify(a);})()",result->{
            if(web==null||isFinishing()||isDestroyed())return;
            String body=unquote(result);
            String state="failed",reason="";int count=0;
            try{
                org.json.JSONObject progress=new org.json.JSONObject(body);
                state=progress.optString("status","failed");reason=progress.optString("reason","");
                org.json.JSONArray items=progress.optJSONArray("items");count=items==null?0:items.length();
            }catch(Exception ignored){}
            String stamp=state+":"+count+(reason.isEmpty()?"":":"+reason);
            if(!stamp.equals(lastAcademicState)){lastAcademicState=stamp;log("academic "+target+" "+stamp+" attempt="+attempt);}
            if("pending".equals(state)&&attempt<200){
                if(count>0)status.setText("正在读取学校数据…已读取 "+count+" 条");
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->waitForAcademic(url,attempt+1,target),600);
                return;
            }
            if("complete".equals(state)){log("academic shape bytes="+body.length());saveAcademic(body,target);return;}
            String failure;
            if("login".equals(reason))failure="学校登录已失效";
            else if("no-term".equals(reason))failure="学校没有给出当前学年学期";
            else if("blocked".equals(reason)||"endpoint".equals(reason)||"host".equals(reason))failure="学校数据地址未通过校验";
            else if("script".equals(reason)||"http".equals(reason))failure="学校数据查询没有成功";
            else failure="学校数据查询未成功";
            if(syncAll){finishAcademicStage(target,failure);return;}
            if("login".equals(reason)){if(!authenticationAccepted)requestReauth("学校登录已失效，请重新验证");else showImportError("学校登录已失效，请重新登录后再试");return;}
            if("no-term".equals(reason)){showImportError("学校没有给出当前学年学期，请先打开一次课表确认学期后重试");return;}
            if("blocked".equals(reason)||"endpoint".equals(reason)||"host".equals(reason)){showImportError("学校数据地址未通过校验，已停止读取");return;}
            if("script".equals(reason)||"http".equals(reason)){showImportError("学校数据查询没有成功，请稍后重试");return;}
            showImportError("学校数据查询未成功，请确认登录仍然有效后重试");
        });
    }
    private void saveAcademic(String body,String target) {
        final String source=web==null?"":web.getUrl();
        new Thread(()->{
            try{
                org.json.JSONObject payload=new org.json.JSONObject(body);
                org.json.JSONObject student=payload.optJSONObject("student");
                String number=student==null?"":student.optString("number","").trim();
                if(!SessionPolicy.sameAccount(pendingUsername,number))
                    throw new IllegalArgumentException("学校返回的账号与本机账号不一致，已停止保存");
                org.json.JSONObject parsed=AcademicParser.parse(SchoolCatalog.academicKind(target),payload,termHint());
                parsed.put("studentType",postgraduate?"pg":"ug").put("sourceUrl",source==null?"":source);
                org.json.JSONArray items=parsed.optJSONArray("items");
                int count=items==null?0:items.length();
                boolean keepOld=syncAll&&count==0;
                if(keepOld)log("academic skip-empty "+target+" kept previous snapshot");
                log("academic "+(keepOld?"kept":"saved")+" "+target+" records="+count+" term="+parsed.optJSONObject("term").optString("label",""));
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    // 保存前再次校验账号，禁止旧页面的异步响应写进新账号的存储。
                    try{
                        acceptAuthentication();
                        if(!keepOld){new AcademicRepository(SchoolWebActivity.this).save(target,parsed);MainActivity.refreshSyncedData();}
                    }catch(Exception e){stopForServerError("账号状态已变化或无法保存，原有数据未覆盖");return;}
                    if(!syncAll)Toast.makeText(this,keepOld?"当前学期暂无"+("exams".equals(target)?"考试":"成绩")+"，已保留上次数据":"已读取 "+count+" 条记录",Toast.LENGTH_SHORT).show();
                    if(syncAll){
                        if("grades".equals(target))startAcademicStage("exams");
                        else startSecondClassSync();
                        return;
                    }
                    // Reuse the caller list and preserve its parent instead of clearing the task.
                    startActivity(new Intent(this,AcademicActivity.class).putExtra("service",target)
                        .putExtra("postgraduate",postgraduate).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
                    finish();
                });
            }catch(Exception e){
                final String message=e.getMessage()==null?"学校数据格式尚未识别":e.getMessage();
                runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()){if(syncAll)finishAcademicStage(target,message);else showImportError(message);}});
            }
        },"academic-parser").start();
    }
    /** 已保存课表的学期，学校页面没有学年学期下拉时作为兜底查询参数。 */
    private org.json.JSONObject termHint() {
        try{
            org.json.JSONObject timetable=new TimetableRepository(this).read();
            String semester=timetable==null?"":timetable.optString("semester","");
            java.util.regex.Matcher matcher=java.util.regex.Pattern.compile("(\\d{4})-(\\d{4})\\s*学年\\s*第([12])学期").matcher(semester);
            if(!matcher.find())return null;
            return new org.json.JSONObject().put("xnm",matcher.group(1)).put("xqm","2".equals(matcher.group(3))?"12":"3");
        }catch(Exception e){return null;}
    }
    private void extractTimetable(String url) {
        if(web==null||isFinishing()||isDestroyed())return;
        web.evaluateJavascript(timetableScript,value->{
            // Keep parsing off the UI thread; raw page content is never persisted or logged.
            new Thread(()->{
                try {
                    if(value==null||value.length()>8000000) throw new IllegalArgumentException("课表内容过大，请只打开当前学期个人课表");
                    Object outer=new JSONTokener(value).nextValue();
                    if(!(outer instanceof String)) throw new IllegalArgumentException("无法读取课表页面，请重新查询后重试");
                    org.json.JSONObject extraction=new org.json.JSONObject((String)outer);
                    if(extraction.has("error")) throw new IllegalArgumentException(extraction.optString("error"));
                    String source=extraction.optString("sourceUrl","");
                    if(!SchoolCatalog.isAcademicUrl(source)) throw new IllegalArgumentException("课表必须来自学校教务系统");
                    org.json.JSONObject parsed=TimetableParser.parse(extraction);
                    String owner=autoSync?pendingUsername:new SchoolAccount(this).username(postgraduate);
                    org.json.JSONArray raw=extraction.optJSONArray("raw");
                    if(raw!=null)for(int i=0;i<raw.length();i++){
                        org.json.JSONObject carrier=raw.optJSONObject(i),data=carrier==null?null:carrier.optJSONObject("data"),student=data==null?null:data.optJSONObject("xsxx");
                        if(student!=null){
                            String xh=student.optString("XH","");
                            if(!SessionPolicy.sameAccount(owner,xh))
                                throw new IllegalArgumentException("学校返回的账号与本机账号不一致，已停止保存");
                            if(student.opt("XM") instanceof String){parsed.put("studentName",student.getString("XM")).put("studentOwner",owner);break;}
                        }
                    }
                    org.json.JSONArray rows=parsed.optJSONArray("courses");
                    log("parsed "+parsed.optString("semester")+" courses="+(rows==null?0:rows.length())+" weeks="+parsed.optInt("termWeeks",0));
                    parsed.put("sourceUrl",source).put("studentType",postgraduate?"pg":"ug").put("importedAt",System.currentTimeMillis());
                    runOnUiThread(()->{
                        resetImportButton();
                        if(isFinishing()||isDestroyed()) return;
                        if(!isCurrentSession()){showImportError("账号已切换，已停止保存课表");return;}
                        if(!url.equals(web.getUrl())) { showImportError("页面已跳转，请重新打开课表再导入"); return; }
                        if(autoSync)saveAutomaticTimetable(parsed);else previewTimetable(parsed);
                    });
                } catch(Exception e) {
                    final String message=e.getMessage()==null?"课表格式尚未识别":e.getMessage();
                    runOnUiThread(()->{resetImportButton(); if(!isFinishing()&&!isDestroyed()) showImportError(message);});
                }
            },"timetable-parser").start();
        });
    }
    private void resetImportButton() { importing=false; if(importButton!=null){importButton.setEnabled(true);importButton.setText(autoSync?"手动导入":"导入");} }
    private void showImportError(String message) {
        if(autoSync){offerManualImport(message);return;}
        String detail=message.length()>200?message.substring(0,200):message;
        new AlertDialog.Builder(this).setTitle("暂未识别完整课表").setMessage(detail+"\n\n请在学校个人课表页重新点击“查询”，再点“导入”。原有本机课表未改动。")
            .setPositiveButton("继续查询",null).show();
    }
    private void previewTimetable(org.json.JSONObject parsed) {
        org.json.JSONArray courses=parsed.optJSONArray("courses");
        if(courses==null||courses.length()==0) { showImportError("当前学期没有识别到课程"); return; }
        TimetableRepository repository=new TimetableRepository(this);
        org.json.JSONObject old=repository.read();
        try {
            int maxWeek=20; for(int i=0;i<courses.length();i++) maxWeek=Math.max(maxWeek,courses.getJSONObject(i).getInt("endWeek"));
            boolean sameSemester=!parsed.optString("semester","").isEmpty()&&parsed.optString("semester").equals(old.optString("semester"));
            parsed.put("totalWeeks",Math.max(maxWeek,Math.max(sameSemester?old.optInt("totalWeeks",20):20,parsed.optInt("termWeeks",0))));
            parsed.put("startDate",sameSemester?old.optString("startDate",""):firstWeekMonday(parsed.optString("termStart","")));
        } catch(org.json.JSONException e) { showImportError("课程范围无效"); return; }
        LinearLayout body=new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); body.setPadding(dp(20),dp(8),dp(20),dp(12));
        TextView summary=CampusUi.text(this,"",14,CampusUi.INK); summary.setLineSpacing(dp(5),1);summary.setText("识别到 "+courses.length()+" 条课程安排\n"+(parsed.optString("semester","").isEmpty()?"请核对当前学期":parsed.optString("semester"))+(parsed.optString("termStart","").isEmpty()?"":"\n开学日期："+parsed.optString("termStart")+"（学校周次表）")+"\n确认后替换当前身份的本机课表。请核对课程、周次和教室。");body.addView(summary);
        TextView semesterLabel=CampusUi.text(this,"",12,CampusUi.MUTED);semesterLabel.setText("学期名称");semesterLabel.setPadding(0,dp(12),0,0);body.addView(semesterLabel);
        EditText semesterInput=new EditText(this);semesterInput.setTextSize(14);semesterInput.setTextColor(CampusUi.INK);semesterInput.setSingleLine(true);semesterInput.setHint("如：2026–2027学年 第一学期");semesterInput.setText(parsed.optString("semester",""));
        semesterInput.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});body.addView(semesterInput);
        for(int i=0;i<courses.length();i++) {
            org.json.JSONObject c=courses.optJSONObject(i); if(c==null) continue;
            LinearLayout card=CampusUi.column(this);card.setPadding(dp(15),dp(14),dp(15),dp(14));card.setBackground(CampusUi.shape(this,CampusUi.SOFT,8));
            TextView name=CampusUi.text(this,c.optString("name"),16,CampusUi.INK);name.setTypeface(null,android.graphics.Typeface.BOLD);card.addView(name);
            String days="一二三四五六日";TextView line=CampusUi.text(this,"周"+days.charAt(c.optInt("weekday")-1)+"  第"+c.optInt("startPeriod")+"–"+c.optInt("endPeriod")+"节 · "+c.optString("room","")+"\n周次："+c.optJSONArray("weeks")+"\n教师："+c.optString("teacher",""),12,CampusUi.MUTED);line.setLineSpacing(dp(4),1);line.setPadding(0,dp(8),0,0);card.addView(line);
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(10);body.addView(card,cp);
        }
        ScrollView scroll=new ScrollView(this);scroll.addView(body);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("确认导入课表").setView(scroll).setNegativeButton("取消",null).setPositiveButton("导入本机",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try {
                String semester=semesterInput.getText().toString().trim();
                if(!isCurrentSession()){dialog.dismiss();showImportError("账号已切换，已停止保存课表");return;}
                if(semester.isEmpty()){semesterInput.setError("请确认本次导入的学期名称");return;}
                boolean sameSemester=semester.equals(old.optString("semester",""));
                parsed.put("semester",semester).put("startDate",sameSemester?old.optString("startDate",""):"");
                if(sameSemester)parsed.put("totalWeeks",Math.max(parsed.optInt("totalWeeks",20),old.optInt("totalWeeks",20)));
                repository.save(parsed);saveProfileName(parsed);dialog.dismiss();Toast.makeText(this,"课表已导入，可离线查看",Toast.LENGTH_LONG).show();
                startActivity(new Intent(this,MainActivity.class).putExtra("tab",0).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));finish();
            } catch(RuntimeException|org.json.JSONException e) { showImportError(e.getMessage()==null?"本机保存失败":e.getMessage()); }
        }));dialog.show();
    }
    private void showMenu() {
        if(isElectricityQuery()){
            new AlertDialog.Builder(this).setTitle("宿舍电费").setItems(new String[]{"重新加载"},
                (dialog,which)->web.reload()).show();
            return;
        }
        String[] items=SchoolCatalog.isAcademic(service)
            ?new String[]{"重新加载","前往学校系统首页","保存当前页","在系统浏览器打开","学校统一门户"}
            :new String[]{"重新加载","前往学校系统首页","在系统浏览器打开","学校统一门户"};
        new AlertDialog.Builder(this).setTitle("学校服务").setItems(items,(d,which)->{
            if(which==0){if(usesCampusPayment()){portalEntryPending="electricity".equals(service);web.loadUrl(SchoolCatalog.CARD_ENTRY);}else web.reload();}
            else if(which==1) web.loadUrl("auth".equals(service)?SchoolCatalog.AUTH:SchoolCatalog.isAcademic(service)?(postgraduate?SchoolCatalog.PG_HOME:SchoolCatalog.UG_HOME):"card".equals(service)?SchoolCatalog.CARD_ENTRY:SchoolCatalog.CARD_HOME);
            else if(which==items.length-1) web.loadUrl(SchoolCatalog.PORTAL);
            else if(which==2&&SchoolCatalog.isAcademic(service)) saveCurrentPage();
            else { String url=web.getUrl(); if(url!=null) confirmExternal(url); }
        }).show();
    }
    private void saveCurrentPage() {
        final String url=web.getUrl();
        if(!SchoolCatalog.isAcademicUrl(url)||url.toLowerCase(Locale.ROOT).contains("login")) {
            new AlertDialog.Builder(this).setMessage("请先在教务系统中登录，并打开对应的个人数据页面。").setPositiveButton("知道了",null).show(); return;
        }
        new AlertDialog.Builder(this).setTitle("保存当前教务页？").setMessage("将把当前页面可见的文字保存到本机，便于离线查阅。请确认已打开自己的"+SchoolCatalog.title(service)+"页面。付款码和充值页面不能保存。")
            .setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->{
                // evaluateJavascript returns a value only; no bridge is exposed to remote content.
                web.evaluateJavascript("(function(){return JSON.stringify({url:location.href,title:document.title,text:document.body?document.body.innerText.slice(0,200000):''});})()",value->{
                    try {
                        if(!url.equals(web.getUrl())) throw new IllegalStateException("页面已跳转，请重新保存");
                        Object result=new JSONTokener(value).nextValue();
                        org.json.JSONObject snapshot=new org.json.JSONObject((String)result);
                        if(!SchoolCatalog.isAcademicUrl(snapshot.getString("url"))||!url.equals(snapshot.getString("url"))) throw new IllegalStateException("页面来源已变化");
                        String body=snapshot.getString("text").trim(); if(body.length()<10) throw new IllegalStateException("当前页面没有可保存的文字");
                        String stamp=new SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.CHINA).format(new Date());
                        boolean ok=getSharedPreferences("academic_snapshots",MODE_PRIVATE).edit().putString(new SchoolAccount(this).snapshotKey(postgraduate,service),"保存时间："+stamp+"\n来源："+safeHost(url)+"\n\n"+body).commit();
                        if(!ok) throw new IllegalStateException("本机保存失败"); Toast.makeText(this,"页面文字已保存",Toast.LENGTH_SHORT).show();
                    } catch(Exception e) { Toast.makeText(this,"保存失败，请保持页面不跳转并重试",Toast.LENGTH_LONG).show(); }
                });
            }).show();
    }
    private void startCardPayment(String url,int version){
        if(cardPaying||web==null||version!=pageVersion||!isCurrentSession()||!isPaymentSource()||!SchoolCatalog.isAlipayCashierUrl(url))return;
        cardPaying=true;final int payId=++cardPayId;
        try{
            // Construct only after the user has confirmed the SDK privacy notice and payment handoff.
            if(cardPayTask==null)cardPayTask=new com.alipay.sdk.app.PayTask(this);
            boolean accepted=cardPayTask.payInterceptorWithUrl(url,true,result->runOnUiThread(()->finishCardPayment(version,payId)));
            if(!accepted){cardPaying=false;status.setText("支付宝未识别该支付链接 · 已停止，不会重复提交充值");}
        }catch(RuntimeException e){cardPaying=false;status.setText("支付宝支付服务未能启动 · 请先核对充值记录，不要重复提交");}
    }
    private void finishCardPayment(int version,int payId){
        if(!cardPaying||payId!=cardPayId)return;
        cardPaying=false;
        if(web==null||isFinishing()||isDestroyed()||version!=pageVersion||!isCurrentSession())return;
        // A callback is not proof of payment; ignore its result URL and refresh only the known school entry.
        cardResetAfterPay=true;portalEntryPending="electricity".equals(service);web.loadUrl(SchoolCatalog.CARD_ENTRY);
    }
    private void confirmExternal(String url) {
        if(isElectricityQuery()){
            status.setText("电费查询已停止外部跳转，请返回后重试");
            return;
        }
        final boolean sdk=usesCampusPayment()&&SchoolCatalog.isAlipayCashierUrl(url);
        final Intent external=sdk?null:externalIntent(url);
        if((!sdk&&external==null)||((sdk||external.getPackage()!=null)&&(!isPaymentSource()||!isCurrentSession()))) {
            Toast.makeText(this,"此链接暂不支持，请从学校官方入口办理",Toast.LENGTH_LONG).show(); return;
        }
        if(sdk&&cardPaying){Toast.makeText(this,"支付宝操作尚未结束，请先返回并核对充值记录",Toast.LENGTH_LONG).show();return;}
        final int version=pageVersion;
        String scheme=sdk?"alipays":external.getData().getScheme();
        String app=scheme.equalsIgnoreCase("https")?"浏览器（"+safeHost(url)+"）":scheme.equalsIgnoreCase("weixin")?"微信":"支付宝";
        String message=sdk?"继续将使用支付宝支付服务，SDK 可能处理设备、应用和网络信息以完成支付及安全校验。请阅读支付宝支付 SDK 隐私说明。\n\n请在支付宝核对收款方与金额后自行付款。返回本应用不代表已到账，请核对学校充值记录。"
            :"将交给外部应用处理。若涉及缴费，请在支付页面核对收款方、金额和房间号；本应用不会自动确认付款。";
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("打开"+app+"？").setMessage(message)
            .setNegativeButton("取消",null).setPositiveButton("打开",(d,w)->{
                if(sdk){startCardPayment(url,version);return;}
                try { if(external.getPackage()==null||(version==pageVersion&&isCurrentSession()&&isPaymentSource()))startActivity(external); }
                catch(ActivityNotFoundException|SecurityException e) { Toast.makeText(this,"未找到可用的支付应用或浏览器，请安装后重新打开校园卡入口",Toast.LENGTH_LONG).show(); }
            });
        if(sdk)dialog.setNeutralButton("隐私说明",(d,w)->{
            try{startActivity(externalIntent("https://opendocs.alipay.com/open/54/01g6qm"));}
            catch(ActivityNotFoundException|SecurityException e){Toast.makeText(this,"请在浏览器查看支付宝支付 SDK 隐私说明",Toast.LENGTH_LONG).show();}
        });
        dialog.show();
    }
    @Override public void onBackPressed() {
        leaveSchool();
    }
    @Override protected void onPause() { cardForeground=false;stopCardWatch();if(web!=null&&!mainPreviewed) web.onPause(); CookieManager.getInstance().flush(); super.onPause(); }
    @Override protected void onResume() { super.onResume();cardForeground=true; if(web!=null){web.onResume();startCardWatch();} }
    @Override protected void onStop(){super.onStop();if("code".equals(service)&&!autoSync&&!isFinishing()){retainPayment=false;finish();}}
    @Override protected void onDestroy() {
        if(autoSync&&isFinishing())SchoolSession.endReauth(this,authFlowId);
        autoHandler.removeCallbacksAndMessages(null);pendingPassword="";
        if(web!=null) {
            if(retainPayment&&!navigationFailed&&!paymentOwner.isEmpty()&&paymentOwner.equals(PaymentCodeWebView.owner(this,postgraduate)))PaymentCodeWebView.retain(web,paymentOwner);
            else{web.stopLoading();web.setWebChromeClient(null);web.setWebViewClient(new WebViewClient());web.destroy();}
            web=null;
        }
        // 载入、推理、自检与关闭依次执行，避免退出时关闭仍在运行的原生会话。
        captchaDestroyed=true;
        captchaWorker.execute(()->{if(captchaSolver!=null){captchaSolver.close();captchaSolver=null;}});
        captchaWorker.shutdown();
        super.onDestroy();
    }
}
