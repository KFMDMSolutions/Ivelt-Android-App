package com.kfmdmsolutions.ivelt;

import android.app.IntentService;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.Context;
import android.content.IntentFilter;
import android.content.SharedPreferences;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.service.notification.StatusBarNotification;
import android.text.Html;
import android.text.format.DateUtils;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.TaskStackBuilder;
import androidx.preference.PreferenceManager;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import com.kfmdmsolutions.ivelt.Utilities.Logger;
import com.kfmdmsolutions.ivelt.Utilities.Utils;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import static android.content.Intent.ACTION_BATTERY_CHANGED;
import static android.os.BatteryManager.EXTRA_PLUGGED;
import static com.kfmdmsolutions.ivelt.MainActivity.EXTRA_URL;
import static java.text.DateFormat.MEDIUM;

/**
 * An {@link IntentService} subclass for handling asynchronous task requests in
 * a service on a separate handler thread.
 */
public class NotificationService extends Service {

    public static final String DIRECT_MESSAGES_NOTIFICATION_CHANNEL = "DM";
    public static final String QUOTES_NOTIFICATION_CHANNEL = "Quotes";
    public static final String BOOKMARK_NOTIFICATION_CHANNEL = "BM";

    public static final String THANKS_NOTIFICATION_CHANNEL = "thanks";
    public static final String OTHER_NOTIFICATION_CHANNEL = "other";

    public static final String SERVICE_NOTIFICATION_CHANNEL = "service";
    public static final String SENT_NOTIFICATION_LIST = "SentNotificationList";
    public static NotificationService instance;

    public static final String ACTION_UPDATE_DELAY_TIME = "com.android.cts.ivelt.notification.service.action.update.delay.time";
    public static final String ACTION_CHECK_NOTIFICATIONS = "com.android.cts.ivelt.notification.service.action.check.notifications";
    public static final String ACTION_SAVE_NOTIFICATION_LIST = "com.android.cts.ivelt.notification.service.action.save.notification.list";
    public static final String ACTION_UPDATE_NOTIFICATIONS = "com.android.cts.ivelt.notification.service.action.update.notifications";
    public static final String ACTION_DISMISS_NOTIFICATION = "com.android.kfmdm.notification.service.action.dismiss.notification";
    public static final String ACTION_MARK_NOTIFICATION_READ = "com.android.kfmdm.notification.service.action.mark.notification.read";
    public static final String ACTION_PAUSE_NOTIFICATIONS = "com.android.kfmdm.notification.service.action.pause.notifications";
    public static final String ACTION_MARK_SIGN_OUT = "com.android.kfmdm.notification.service.action.mark.sign.out";

    public static final String EXTRA_NOTIFICATION_ID = "com.android.kfmdm.notification.service.extra.notification.id";

    public static final int ID_PAUSE_NOTIFICATIONS = 300;
    public static final int ID_SIGN_OUT = 301;

    private int pluggedInDelay;
    private int batteryDelay;

    private static ConcurrentLinkedQueue<Long> sentNotificationQueue;
    private Runnable runnable;
    private PowerManager.WakeLock wakeLock;

    private static final OkHttpClient okHttpClient = new OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build();

    public static NotificationService getInstance() {
        if (instance == null) {
            instance = new NotificationService();
        }
        return instance;
    }

    public static void initChannels(Context context) {
        createNotificationChannel(context, "Direct Messages", "Show a notification when you get a direct message", DIRECT_MESSAGES_NOTIFICATION_CHANNEL);
        createNotificationChannel(context, "Quotes", "Show a notification when someone quotes you", QUOTES_NOTIFICATION_CHANNEL);
        createNotificationChannel(context, "Bookmarks", "Show a notification when there is a new post in a thread you bookmarked", BOOKMARK_NOTIFICATION_CHANNEL);
        createNotificationChannel(context, "Thanks", "Show a notification when someone thanks your post", THANKS_NOTIFICATION_CHANNEL);
        createNotificationChannel(context, "Other Notifications", "Show other notifications, e. g. Report closed, Notification Accepted etc.", OTHER_NOTIFICATION_CHANNEL);
        createNotificationChannel(context, "Service Notifications", "Show app service notifications - needed for updating the notification", SERVICE_NOTIFICATION_CHANNEL);
    }

    private static void createNotificationChannel(Context context, String name, String description, String channelID) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            int importance = channelID.equals(SERVICE_NOTIFICATION_CHANNEL) ? NotificationManager.IMPORTANCE_MIN : NotificationManager.IMPORTANCE_HIGH;
            NotificationChannel channel = new NotificationChannel(channelID, name, importance);
            if (channelID.equals(SERVICE_NOTIFICATION_CHANNEL)) {
                channel.setShowBadge(false);
            }
            channel.setDescription(description);
            if (context != null) {
                NotificationManager notificationManager = (NotificationManager) context.getSystemService(NOTIFICATION_SERVICE);
                notificationManager.createNotificationChannel(channel);
            }
        }
    }

    public static void startNotificationService(Context context, String action) {
        Intent intent = new Intent(context, NotificationService.class);
        intent.setAction(action);
        context.startService(intent);
    }

    public static void checkNotifications(Context context) {
        Intent intent = new Intent(context, NotificationService.class);
        intent.setAction(ACTION_CHECK_NOTIFICATIONS);
        context.startService(intent);
    }

    private static String extractChromeMajor(String userAgent) {
        if (userAgent == null) return "159";
        Matcher m = Pattern.compile("Chrome/(\\d+)").matcher(userAgent);
        return m.find() ? m.group(1) : "159";
    }

    private static Request.Builder browserRequestBuilder(String url, String userAgent, String cookies) {
        String chromeMajor = extractChromeMajor(userAgent);
        Request.Builder builder = new Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Sec-Fetch-Dest", "document")
                .header("Sec-Fetch-Mode", "navigate")
                .header("Sec-Fetch-Site", "same-origin")
                .header("Sec-Fetch-User", "?1")
                .header("Upgrade-Insecure-Requests", "1")
                .header("Referer", "https://www.ivelt.com/forum/")
                .header("Sec-CH-UA", "\"Android WebView\";v=\"" + chromeMajor + "\", \"Chromium\";v=\"" + chromeMajor + "\", \"Not?A_Brand\";v=\"24\"")
                .header("Sec-CH-UA-Mobile", "?1")
                .header("Sec-CH-UA-Platform", "\"Android\"");
        if (cookies != null && !cookies.isEmpty()) {
            builder.header("Cookie", cookies);
        }
        return builder;
    }

    private static boolean isCloudflareChallenge(int code, String body) {
        if (body == null) {
            return code == 403 || code == 503;
        }
        String matched = null;
        if (body.contains("<title>Just a moment...</title>")) {
            matched = "title_just_a_moment";
        } else if (body.contains("id=\"challenge-error-text\"")) {
            matched = "challenge_error_text";
        } else if (body.contains("cf_chl_opt")) {
            matched = "cf_chl_opt";
        } else if (code == 403 || code == 503) {
            matched = "http_" + code;
        }
        if (matched != null) {
            Log.d("CF_DBG", "Challenge matched: " + matched);
            return true;
        }
        return false;
    }

    public static void checkForNotifications(Context context) {
        ConnectivityManager connectivityManager = (ConnectivityManager) context.getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo networkInfo = connectivityManager.getActiveNetworkInfo();

        boolean connected = networkInfo != null && networkInfo.isConnected();
        if (!connected) {
            Logger.getInstance(context).log("Not checking for updates, not connected to internet");
            return;
        }
        String url = "https://www.ivelt.com/forum/ucp.php?i=ucp_notifications";
        Utils.executeAsync(() -> {
            if (sentNotificationQueue == null) {
                initializeSNQ(context);
                if (sentNotificationQueue == null) {
                    sentNotificationQueue = new ConcurrentLinkedQueue<>();
                }
            }
            try {
                String userAgent = android.webkit.WebSettings.getDefaultUserAgent(context.getApplicationContext());
                String cookies = android.webkit.CookieManager.getInstance().getCookie(url);

                Request request = browserRequestBuilder(url, userAgent, cookies).get().build();
                try (Response res = okHttpClient.newCall(request).execute()) {
                    String body = res.body() != null ? res.body().string() : "";
                    boolean hasCf = cookies != null && cookies.contains("cf_clearance");

                    if (isCloudflareChallenge(res.code(), body)) {
                        Logger.getInstance(context).log("Cloudflare challenge (" + res.code() + "); skipping loginAndRetry");
                        return;
                    }

                    Document doc = Jsoup.parse(body, url);
                    Elements notificationList = doc.select(".notification_list");
                    if (notificationList.isEmpty()) {
                        if (doc.selectFirst("form[action*=mode=login]") != null) {
                            loginAndRetry(context);
                        } else {
                            Logger.getInstance(context).log("No .notification_list and no login form; skipping retry");
                        }
                    } else {
                        parseNotificationPage(context, notificationList);
                    }
                }
            } catch (IOException e) {
                Logger.getInstance(context).log("Checking for notifications failed", e);
                e.printStackTrace();
            }
        });
    }

    private static void loginAndRetry(Context context) throws IOException {
        loginAndRetryInternal(context, false);
    }

    private static void loginAndRetryInternal(Context context, boolean isRetry) throws IOException {
        String loginUrl = "https://www.ivelt.com/forum/ucp.php?mode=login";
        String userAgent = android.webkit.WebSettings.getDefaultUserAgent(context.getApplicationContext());
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();

        IveltWebInterface iveltWebInterface = new IveltWebInterface(context);
        String username = iveltWebInterface.getUsername();
        String password = iveltWebInterface.getPassword();
        if (username == null || username.isEmpty() || password == null || password.isEmpty()) {
            Logger.getInstance(context).log("Missing saved username/password for login");
            return;
        }

        String initialCookies = cm.getCookie(loginUrl);
        Map<String, String> sessionCookies = parseCookieHeader(initialCookies);
        if (isRetry) {
            sessionCookies.keySet().removeIf(k -> k.startsWith("phpbb3_"));
            for (String key : parseCookieHeader(initialCookies).keySet()) {
                if (key.startsWith("phpbb3_")) {
                    cm.setCookie("https://www.ivelt.com/forum/", key + "=deleted; expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/");
                    cm.setCookie("https://www.ivelt.com/", key + "=deleted; expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/");
                }
            }
            cm.flush();
        }

        Request getRequest = browserRequestBuilder(loginUrl, userAgent, joinCookieHeader(sessionCookies))
                .get()
                .build();
        String getBody;
        try (Response getRes = okHttpClient.newCall(getRequest).execute()) {
            getBody = getRes.body() != null ? getRes.body().string() : "";
            for (String sc : getRes.headers("Set-Cookie")) {
                putSetCookie(sessionCookies, sc);
            }
            if (isCloudflareChallenge(getRes.code(), getBody)) {
                Logger.getInstance(context).log("Cloudflare challenge on login GET");
                return;
            }
        }

        Document loginDoc = Jsoup.parse(getBody, loginUrl);
        Element form = loginDoc.selectFirst("form[action*=mode=login]");
        if (form == null) {
            Logger.getInstance(context).log("Login form not found on GET");
            return;
        }

        Element submitEl = form.selectFirst("input[type=submit][name=login], button[name=login]");
        String loginVal = (submitEl != null && !submitEl.attr("value").isEmpty())
                ? submitEl.attr("value")
                : "לאג אריין";

        String appLoginVal = valueOfHidden(form, "applogin");
        if (appLoginVal.isEmpty()) {
            appLoginVal = "on";
        }

        String creationTime = valueOfHidden(form, "creation_time");
        String formToken = valueOfHidden(form, "form_token");

        FormBody.Builder formBuilder = new FormBody.Builder()
                .add("mode", "login")
                .add("username", username.trim())
                .add("password", password)
                .add("autologin", "on")
                .add("applogin", appLoginVal)
                .add("login", loginVal)
                .add("redirect", "./index.php?");

        if (!creationTime.isEmpty()) {
            formBuilder.add("creation_time", creationTime);
        }
        if (!formToken.isEmpty()) {
            formBuilder.add("form_token", formToken);
        }

        String postCookies = joinCookieHeader(sessionCookies);
        Request postRequest = browserRequestBuilder(loginUrl, userAgent, postCookies)
                .header("Referer", loginUrl)
                .header("Origin", "https://www.ivelt.com")
                .post(formBuilder.build())
                .build();

        try (Response postRes = okHttpClient.newCall(postRequest).execute()) {
            String postBody = postRes.body() != null ? postRes.body().string() : "";
            String finalUrl = postRes.request().url().toString();

            List<Response> chain = new ArrayList<>();
            for (Response r = postRes; r != null; r = r.priorResponse()) {
                chain.add(r);
            }
            Collections.reverse(chain);

            Map<String, String> authedPhpbbCookies = new LinkedHashMap<>();
            List<String> postCookieSummary = new ArrayList<>();
            int totalPostSetCookies = 0;

            for (Response r : chain) {
                for (String sc : r.headers("Set-Cookie")) {
                    totalPostSetCookies++;
                    putSetCookie(sessionCookies, sc);

                    String namePart = sc.split(";", 2)[0];
                    int eq = namePart.indexOf('=');
                    String name = eq > 0 ? namePart.substring(0, eq).trim() : namePart.trim();
                    String val = eq > 0 ? namePart.substring(eq + 1).trim() : "";
                    boolean isDeleted = val.isEmpty() || "deleted".equalsIgnoreCase(val)
                            || sc.toLowerCase(Locale.ROOT).contains("max-age=0");
                    postCookieSummary.add(name + (isDeleted ? "=DEL" : "=SET(len=" + val.length() + ")"));

                    if (name.startsWith("phpbb3_") && name.endsWith("_u") && !isDeleted && !"1".equals(val)) {
                        authedPhpbbCookies.put(name, val);
                    } else if (name.startsWith("phpbb3_") && name.endsWith("_k") && !isDeleted) {
                        authedPhpbbCookies.put(name, val);
                    }
                }
            }

            // If a redirect hop clobbered u=1 or deleted k, restore the authenticated values from hop 1
            String sidFromRedirect = extractSidParam(finalUrl);
            if (!authedPhpbbCookies.isEmpty()) {
                for (Map.Entry<String, String> e : authedPhpbbCookies.entrySet()) {
                    sessionCookies.put(e.getKey(), e.getValue());
                }
                if (sidFromRedirect != null && !sidFromRedirect.isEmpty()) {
                    for (String key : new ArrayList<>(sessionCookies.keySet())) {
                        if (key.startsWith("phpbb3_") && key.endsWith("_sid")) {
                            sessionCookies.put(key, sidFromRedirect);
                        }
                    }
                }
            }

            if (isCloudflareChallenge(postRes.code(), postBody)) {
                Logger.getInstance(context).log("Cloudflare challenge on login POST");
                return;
            }
            if (postRes.code() >= 400 || postBody.contains("The submitted form was invalid")) {
                Logger.getInstance(context).log("Background login rejected (" + postRes.code() + ")");
                return;
            }

            Document doc = Jsoup.parse(postBody, finalUrl);
            boolean landedOnIndexWithSid = finalUrl.contains("/index.php") && finalUrl.contains("sid=");
            boolean hasLogoutLink = doc.selectFirst("a[href*=mode=logout]") != null
                    || postBody.contains("mode=logout");
            boolean hasLoginPageForm = doc.selectFirst("#login form[action*=mode=login], form#login") != null
                    || (!landedOnIndexWithSid && doc.selectFirst("form[action*=mode=login]") != null);

            String uidCookie = null;
            for (Map.Entry<String, String> e : sessionCookies.entrySet()) {
                if (e.getKey().startsWith("phpbb3_") && e.getKey().endsWith("_u")) {
                    uidCookie = e.getValue();
                    break;
                }
            }
            boolean hasUserCookie = uidCookie != null && !uidCookie.isEmpty() && !"1".equals(uidCookie);

            boolean loginSucceeded = (hasLogoutLink || landedOnIndexWithSid || hasUserCookie)
                    && !hasLoginPageForm;

            if (!loginSucceeded) {
                if (!isRetry && ("1".equals(uidCookie) || postBody.contains("נישט געגאנגען"))) {
                    Log.d("CF_DBG", "Retrying loginAndRetry once after clearing sid cookie");
                    loginAndRetryInternal(context, true);
                    return;
                }

                Element titleEl = doc.selectFirst("title");
                String title = titleEl != null ? titleEl.text() : "(no title)";
                Element pageBody = doc.selectFirst("#page-body");
                String bodySnippet = pageBody != null ? pageBody.text().replaceAll("\\s+", " ").trim() : "";
                if (bodySnippet.length() > 220) {
                    bodySnippet = bodySnippet.substring(0, 220);
                }
                Logger.getInstance(context).log("Login POST did not succeed; skipping cookie sync");
                return;
            }

            // Sync only non-deleted phpbb3_* session cookies explicitly on forum scope
            // so redirect-hop deletions (e.g. k=DEL or u=1) do not clobber CookieManager
            for (Map.Entry<String, String> entry : sessionCookies.entrySet()) {
                String key = entry.getKey();
                String val = entry.getValue();
                if (key.startsWith("phpbb3_") && val != null && !val.isEmpty() && !"deleted".equalsIgnoreCase(val)) {
                    String cookieLine = key + "=" + val + "; Path=/; Secure";
                    cm.setCookie("https://www.ivelt.com/forum/", cookieLine);
                }
            }
            cm.flush();

            // Fetch notifications using the authenticated cookie jar
            String notifUrl = "https://www.ivelt.com/forum/ucp.php?i=ucp_notifications";
            String authedCookieHeader = joinCookieHeader(sessionCookies);
            Request notifRequest = browserRequestBuilder(notifUrl, userAgent, authedCookieHeader)
                    .header("Referer", finalUrl)
                    .get()
                    .build();
            try (Response notifRes = okHttpClient.newCall(notifRequest).execute()) {
                String notifBody = notifRes.body() != null ? notifRes.body().string() : "";
                List<String> notifSetSummary = new ArrayList<>();
                for (String sc : notifRes.headers("Set-Cookie")) {
                    putSetCookie(sessionCookies, sc);
                    String namePart = sc.split(";", 2)[0];
                    int eq = namePart.indexOf('=');
                    notifSetSummary.add(eq > 0 ? namePart.substring(0, eq).trim() : namePart.trim());
                }

                Document notifDoc = Jsoup.parse(notifBody, notifRes.request().url().toString());
                boolean hasNotifLogout = notifDoc.selectFirst("a[href*=mode=logout]") != null
                        || notifBody.contains("mode=logout");
                boolean hasNotifLoginForm = notifDoc.selectFirst("form[action*=mode=login]") != null;
                Element notifTitleEl = notifDoc.selectFirst("title");
                String notifTitle = notifTitleEl != null ? notifTitleEl.text() : "(no title)";

                if (hasNotifLoginForm && !hasNotifLogout) return;

                Elements notificationList = notifDoc.select(".notification_list, #notification_list, .notifications");
                if (!notificationList.isEmpty()) {
                    parseNotificationPage(context, notificationList);
                } else {
                    Logger.getInstance(context).log("Authenticated, but notifications selector empty; title=" + notifTitle);
                }
            }
        }
    }

    private static String extractSidParam(String url) {
        if (url == null) {
            return null;
        }
        int idx = url.indexOf("sid=");
        if (idx < 0) {
            return null;
        }
        String tail = url.substring(idx + 4);
        int amp = tail.indexOf('&');
        return amp >= 0 ? tail.substring(0, amp) : tail;
    }

    private static String valueOfHidden(Element form, String name) {
        if (form == null) {
            return "";
        }
        Element el = form.selectFirst("input[type=hidden][name=" + name + "]");
        return el != null ? el.attr("value") : "";
    }

    private static Map<String, String> parseCookieHeader(String header) {
        Map<String, String> map = new LinkedHashMap<>();
        if (header == null || header.isEmpty()) {
            return map;
        }
        for (String part : header.split(";")) {
            String trimmed = part.trim();
            int eq = trimmed.indexOf('=');
            if (eq > 0) {
                map.put(trimmed.substring(0, eq).trim(), trimmed.substring(eq + 1).trim());
            }
        }
        return map;
    }

    private static void putSetCookie(Map<String, String> jar, String setCookie) {
        if (setCookie == null || setCookie.isEmpty()) {
            return;
        }
        String first = setCookie.split(";", 2)[0].trim();
        int eq = first.indexOf('=');
        if (eq > 0) {
            jar.put(first.substring(0, eq).trim(), first.substring(eq + 1).trim());
        }
    }

    private static String joinCookieHeader(Map<String, String> jar) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : jar.entrySet()) {
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private static void parseNotificationPage(Context context, Elements notificationList) {
        Elements newNotifications = notificationList.select(".row.bg3");
        Elements notifications = newNotifications.select(".notifications");
        List<Integer> ids = new ArrayList<>();
        for (Element element : notifications) {
            NotificationInfo info = new NotificationInfo(element);
            Logger.getInstance(context).log("notificationInfo url is " + info.url + " id is " + info.id);
            ids.add((int) info.id);
            showNotification(context, info);
        }
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        List<Integer> shownNotificationIDs = Arrays.stream(manager.getActiveNotifications()).map(StatusBarNotification::getId).collect(Collectors.toList());
        for (Integer id : shownNotificationIDs) {
            if (!ids.contains(id)) {
                manager.cancel(id);
            }
        }
        if (notifications.isEmpty()) {
            Logger.getInstance(context).log("Do we have notifications? " + (notificationList.first() != null));
        }
        Logger.getInstance(context).log("Notifications found: " + notifications.size());
    }

    private static void showNotification(Context context, NotificationInfo notificationInfo) {
        if (sentNotificationQueue.contains(notificationInfo.id)) {
            Logger.getInstance(context).log("Notification with ID " + notificationInfo.id + " already shown");
            return;
        }
        PendingIntent pendingIntent = getPendingIntent(context, notificationInfo);
        NotificationCompat.Builder notificationBuilder = new NotificationCompat.Builder(context.getApplicationContext(), notificationInfo.channelID)
                .setSmallIcon(R.drawable.ivelt_logo48)
                .setContentTitle(notificationInfo.title)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .addAction(new NotificationCompat.Action(null, context.getString(R.string.dismiss), getDismissIntent(context, notificationInfo)))
                .addAction(new NotificationCompat.Action(null, context.getString(R.string.mark_read), getMarkReadIntent(context, notificationInfo)))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(notificationInfo.text))
                .setPriority(NotificationCompat.PRIORITY_MAX);
        NotificationManagerCompat.from(context.getApplicationContext()).notify((int) notificationInfo.id, notificationBuilder.build());
        sentNotificationQueue.add(notificationInfo.id);
        if (sentNotificationQueue.size() > 50) {
            sentNotificationQueue.remove();
        }
        Logger.getInstance(context).log("Sent notification with ID " + notificationInfo.id);
    }

    private static PendingIntent getSettingsIntent(Context context) {
        Intent intent = new Intent(context.getApplicationContext(), SettingsActivity.class);
        TaskStackBuilder stackBuilder = TaskStackBuilder.create(context.getApplicationContext());
        stackBuilder.addNextIntentWithParentStack(intent);
        return stackBuilder.getPendingIntent(10002, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent getLogoutIntent(Context context) {
        Intent intent = new Intent(context.getApplicationContext(), MainActivity.class);
        intent.setAction("com.kfmdm.ivelt.shortcut.logout");
        TaskStackBuilder stackBuilder = TaskStackBuilder.create(context.getApplicationContext());
        stackBuilder.addNextIntentWithParentStack(intent);
        return stackBuilder.getPendingIntent(10003, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent getPendingIntent(Context context, NotificationInfo info) {
        String openNotification = context.getString(R.string.open_notification);
        String preference = PreferenceManager.getDefaultSharedPreferences(context).getString("click", openNotification);
        Intent intent = new Intent(context.getApplicationContext(), MainActivity.class);
        int id = 10001;
        if (info != null) {
            intent.putExtra(EXTRA_URL, info.url);
            id = (int) info.id;
        }
        TaskStackBuilder stackBuilder = TaskStackBuilder.create(context.getApplicationContext());
        stackBuilder.addNextIntentWithParentStack(intent);
        return stackBuilder.getPendingIntent(id, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    enum NotificationType {
        PRIVATE_MESSAGE(DIRECT_MESSAGES_NOTIFICATION_CHANNEL), QUOTE(QUOTES_NOTIFICATION_CHANNEL), BOOKMARK(BOOKMARK_NOTIFICATION_CHANNEL), THANKS(THANKS_NOTIFICATION_CHANNEL), OTHER(OTHER_NOTIFICATION_CHANNEL);

        String channelID;

        NotificationType(String channelID) {
            this.channelID = channelID;
        }

        static NotificationType findType(String name) {
            if (name == null) {
                return OTHER;
            }
            switch (name.trim()) {
                case "פריוואטע מעסעדזש":
                    return PRIVATE_MESSAGE;
                case "ציטירט":
                    return QUOTE;
                case "תגובה":
                case "נייע אשכול":
                    return BOOKMARK;
                case "באדאנקט געווארן":
                    return THANKS;
                default:
                    return OTHER;
            }
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Thread.UncaughtExceptionHandler defaultUncaughtExceptionHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, exception) -> {
            Logger.getInstance(this).log("Fatal Error", exception);
            if (defaultUncaughtExceptionHandler != null) {
                defaultUncaughtExceptionHandler.uncaughtException(thread, exception);
            }
            System.exit(2);
        });
        handler = new Handler(Looper.myLooper());
        Utils.executeAsync(() -> initializeSNQ(this));
    }

    private static void initializeSNQ(Context context) {
        try {
            FileInputStream fis = context.openFileInput(SENT_NOTIFICATION_LIST);
            ObjectInputStream is = new ObjectInputStream(fis);
            Object object = is.readObject();
            Log.d("SNQ", " object is " + object.getClass());
            sentNotificationQueue = (ConcurrentLinkedQueue<Long>) object;
            Log.d("SNQ", " deserialzed " + sentNotificationQueue);
            is.close();
            fis.close();
        } catch (NullPointerException | IOException | ClassNotFoundException | ClassCastException e) {
            sentNotificationQueue = new ConcurrentLinkedQueue<>();
            Logger.getInstance(context).log("unable to deserialize sent notification queue, created a new one");
            Log.d("SNQ", " error derserializen ", e);
            e.printStackTrace();
        }
    }

    public static class NotificationInfo {
        NotificationType type;
        CharSequence title;
        String channelID;
        CharSequence text;
        String url;
        long id;

        NotificationInfo(Element notificationElement) {
            Elements link = notificationElement.getElementsByTag("a");
            if (link.first() != null) {
                String url = link.first().attr("href");
                Log.d("Notif", url);
                this.id = extractIDFromURL(url);
                this.url = fixURL(url);
            } else {
                Log.d("Notif", "url null");
            }
            Elements title = notificationElement.getElementsByClass("notifications_title");
            if (title.first() != null) {
                Elements strong = title.first().getElementsByTag("strong");
                if (strong.first() != null) {
                    this.title = Html.fromHtml(strong.html(), 0).toString();
                    this.type = NotificationType.findType(this.title.toString());
                    this.channelID = this.type.channelID;
                    Log.d("Notif", "title " + this.title + " type " + this.type);
                }
                this.text = Html.fromHtml(title.first().html(), 0);
            }
        }

        private String fixURL(String url) {
            return url.replace("./", "https://www.ivelt.com/forum/");
        }

        public static long extractIDFromURL(String url) {
            Pattern pattern = Pattern.compile("mark_notification=([^;]*)&");
            Matcher matcher = pattern.matcher(url);
            if (matcher.find()) {
                return Long.parseLong(matcher.group().replaceAll("[^\\d]", ""));
            }
            return -1L;
        }
    }

    private boolean shouldStartForeground(boolean paused, int pluggedInDelay, int batteryDelay) {
        int delayTime = pluggedInDelay + batteryDelay;
        if (paused || (delayTime == 0)) {
            return false;
        }
        if (((long) pluggedInDelay * batteryDelay) > 0L) {
            delayTime = Math.min(pluggedInDelay, batteryDelay);
            Log.d("AppSettings:", delayTime + "");
        }
        return (delayTime < 15 * MINUTE_IN_MILLIS);
    }

    @Override
    public void onDestroy() {
        Logger.getInstance(NotificationService.this).log("StartForeground: Stopping");
        saveNotificationList();
        super.onDestroy();
    }

    private void saveNotificationList() {
        try {
            FileOutputStream fos = openFileOutput(SENT_NOTIFICATION_LIST, Context.MODE_PRIVATE);
            ObjectOutputStream os = new ObjectOutputStream(fos);
            os.writeObject(sentNotificationQueue);
            os.close();
            fos.close();
        } catch (IOException e) {
            Log.d("SNQ", "unable to save ", e);
        }
    }

    private static final int MINUTE_IN_MILLIS = 60 * 1000;
    private static final int HOUR_IN_MILLIS = 60 * MINUTE_IN_MILLIS;

    private int convertDurationStringToMilliSeconds(String duration) {
        duration = duration == null ? "" : duration;
        switch (duration) {
            case "Every minute":
                return MINUTE_IN_MILLIS;
            case "Once in 5 minutes":
                return 5 * MINUTE_IN_MILLIS;
            case "Once in 10 minutes":
                return 10 * MINUTE_IN_MILLIS;
            case "Once in 15 minutes":
                return 15 * MINUTE_IN_MILLIS;
            case "Once every half hour":
                return 30 * MINUTE_IN_MILLIS;
            case "Once every hour":
                return HOUR_IN_MILLIS;
            case "Once in 2 hours":
                return 2 * HOUR_IN_MILLIS;
            case "Once in 3 hours":
                return 3 * HOUR_IN_MILLIS;
            case "Once in 6 hours":
                return 6 * HOUR_IN_MILLIS;
            case "Once in 12 hours":
                return 12 * HOUR_IN_MILLIS;
            case "Once a day":
                return 24 * HOUR_IN_MILLIS;
            case "Never":
            default:
                return 0;
        }
    }

    public NotificationService() {
        super();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    Handler handler;
    private static final int SERVICE_NOTIFICATION_ID = 1000;

    private void startForeground() {
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        if (wakeLock == null) {
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                    "Ivelt::notificationWakeLock");
            wakeLock.acquire();
        }
        BatteryManager batteryManager = (BatteryManager) getSystemService(BATTERY_SERVICE);
        Notification notification = updateServiceNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(SERVICE_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(SERVICE_NOTIFICATION_ID, notification);
        }
        registerReceiver(powerBroadcastReceiver, new IntentFilter(ACTION_BATTERY_CHANGED));
        isCharging = batteryManager.isCharging();
        startTimer();
    }

    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);
    ScheduledFuture<?> scheduledFuture;

    private void startTimer() {
        long period = getPeriod();
        if (scheduledFuture != null) {
            Logger.getInstance(NotificationService.this).log("StartForeground: Cancelling Before starting");
            scheduledFuture.cancel(false);
        }
        if (handler != null && runnable != null) {
            handler.removeCallbacks(runnable);
        }
        if (period > 0) {
            runnable = new Runnable() {
                @Override
                public void run() {
                    Logger.getInstance(NotificationService.this).log("Checking for notifications");
                    checkForNotifications(NotificationService.this);
                    lastUpdatedTime = System.currentTimeMillis();
                    updateServiceNotification();
                    Logger.getInstance(NotificationService.this).log("Scheduling next check in " + period);
                    handler.postDelayed(this, period);
                }
            };
            long delay = getDelay();
            Logger.getInstance(NotificationService.this).log("StartForeground: Scheduling with delay " + delay + " period " + period + " Powered " + isCharging);
            handler.postDelayed(runnable, delay);
        }
        updateServiceNotification();
    }

    private long getDelay() {
        Log.d("StartForeground", "Last updated = " + lastUpdatedTime);
        if (lastUpdatedTime == 0) {
            return 0;
        }
        long period = getPeriod();
        long elapsedTime = System.currentTimeMillis() - lastUpdatedTime;
        return Math.max(0, period - elapsedTime);
    }

    private long getPeriod() {
        if (isCharging) {
            return pluggedInDelay;
        } else {
            return batteryDelay;
        }
    }

    boolean isCharging;
    BroadcastReceiver powerBroadcastReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            boolean isCharging = intent.getIntExtra(EXTRA_PLUGGED, -1) > 0;
            Log.d("StartForeground", "Receiving " + intent.getAction() + " " + isCharging + " " + intent.getIntExtra(EXTRA_PLUGGED, -1));
            if (isCharging != NotificationService.this.isCharging) {
                NotificationService.this.isCharging = isCharging;
                updateServiceNotification();
                updateTimer();
            }
        }
    };

    private long lastUpdatedTime;

    private void updateTimer() {
        if (scheduledFuture != null) {
            Logger.getInstance(NotificationService.this).log("StartForeground: Cancelling because updating");
            if (handler != null && runnable != null) {
                handler.removeCallbacks(runnable);
            }
            startTimer();
        }
    }

    private Notification updateServiceNotification() {
        String periodString = DateUtils.formatElapsedTime(getPeriod() / 1000);
        String lastUpdated = "Never";
        if (lastUpdatedTime > 0) {
            lastUpdated = DateUtils.formatSameDayTime(lastUpdatedTime, System.currentTimeMillis(), MEDIUM, MEDIUM).toString();
        }
        String powerString = this.isCharging ? " when plugged In" : " when on battery";

        Log.d("DateNotif", "periodString " + periodString + " lastUpdated " + lastUpdated);
        NotificationCompat.Builder notificationBuilder = new NotificationCompat.Builder(getApplicationContext(), SERVICE_NOTIFICATION_CHANNEL)
                .setSmallIcon(R.drawable.ivelt_logo48)
                .setUsesChronometer(true)
                .setWhen(lastUpdatedTime)
                .setSilent(true)
                .addAction(new NotificationCompat.Action(1, "Check Now", getUpdateIntent()))
                .addAction(new NotificationCompat.Action(1, "Settings", getSettingsIntent(this)))
                .addAction(new NotificationCompat.Action(1, "Logout", getLogoutIntent(this)))
                .setContentIntent(getPendingIntent(this, null))
                .setContentTitle("Notifications updated at: " + lastUpdated)
                .setContentText("Updates every " + periodString + powerString)
                .setPriority(NotificationCompat.PRIORITY_MIN);

        Notification notification = notificationBuilder.build();
        NotificationManagerCompat.from(this).notify(SERVICE_NOTIFICATION_ID, notification);
        return notification;
    }

    private PendingIntent getUpdateIntent() {
        Intent intent = new Intent(getApplicationContext(), NotificationService.class);
        intent.setAction(ACTION_UPDATE_NOTIFICATIONS);
        return PendingIntent.getService(getApplicationContext(), 2, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent getDismissIntent(Context context, NotificationInfo info) {
        Intent intent = new Intent(context.getApplicationContext(), NotificationService.class);
        intent.setAction(ACTION_DISMISS_NOTIFICATION);
        Log.d("MNRID", "Putting id di " + info.id);
        intent.putExtra(EXTRA_NOTIFICATION_ID, info.id);
        return PendingIntent.getService(context.getApplicationContext(), (int) info.id, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent getMarkReadIntent(Context context, NotificationInfo info) {
        Intent intent = new Intent(context.getApplicationContext(), NotificationService.class);
        intent.setAction(ACTION_MARK_NOTIFICATION_READ);
        Log.d("MNRID", "Putting id mri " + info.id);
        intent.putExtra(EXTRA_NOTIFICATION_ID, info.id);
        intent.putExtra(EXTRA_URL, info.url);
        return PendingIntent.getService(context.getApplicationContext(), (int) info.id, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private void stopForeground() {
        if (wakeLock != null) {
            wakeLock.release();
            wakeLock = null;
        }
        Logger.getInstance(NotificationService.this).log("StartForeground: Cancelling because stopping");
        if (handler != null && runnable != null) {
            handler.removeCallbacks(runnable);
        }
        try {
            unregisterReceiver(powerBroadcastReceiver);
        } catch (IllegalArgumentException ise) {
            Logger.getInstance(this).log("Unregister receiver failed, receiver not registered");
        }
        super.stopForeground(true);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            switch (intent.getAction()) {
                case ACTION_UPDATE_NOTIFICATIONS:
                    checkForNotifications(getApplicationContext());
                    lastUpdatedTime = System.currentTimeMillis();
                    updateServiceNotification();
                    break;
                case ACTION_CHECK_NOTIFICATIONS:
                    checkForNotifications(getApplicationContext());
                    break;
                case ACTION_UPDATE_DELAY_TIME:
                    updateCheckTimes();
                    break;
                case ACTION_SAVE_NOTIFICATION_LIST:
                    saveNotificationList();
                    break;
                case ACTION_MARK_NOTIFICATION_READ:
                    String url = intent.getStringExtra(EXTRA_URL);
                    long mnrid = intent.getLongExtra(EXTRA_NOTIFICATION_ID, -1);
                    Log.d("MNRID", mnrid + "");
                    if (url != null) {
                        Utils.executeAsync(() -> {
                            try {
                                String userAgent = android.webkit.WebSettings.getDefaultUserAgent(getApplicationContext());
                                String cookies = android.webkit.CookieManager.getInstance().getCookie(url);
                                Request request = browserRequestBuilder(url, userAgent, cookies).get().build();
                                try (Response res = okHttpClient.newCall(request).execute()) {
                                    if (res.code() < 400 && mnrid > 0) {
                                        NotificationManagerCompat.from(getApplicationContext()).cancel((int) mnrid);
                                    }
                                }
                            } catch (IOException e) {
                                e.printStackTrace();
                            }
                        });
                    }
                    break;
                case ACTION_DISMISS_NOTIFICATION:
                    long id = intent.getLongExtra(EXTRA_NOTIFICATION_ID, -1);
                    Log.d("MNRID", id + "");
                    if (id > 0) {
                        NotificationManagerCompat.from(getApplicationContext()).cancel((int) id);
                    }
                    break;
            }
        }
        return START_STICKY;
    }

    private void updateCheckTimes() {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(this);
        boolean paused = preferences.getBoolean("pause_notifications", false);
        String plugged_in_delay = preferences.getString("plugged_in", "Never");
        String battery_delay = preferences.getString("battery", "Never");
        pluggedInDelay = convertDurationStringToMilliSeconds(plugged_in_delay);
        batteryDelay = convertDurationStringToMilliSeconds(battery_delay);
        Logger.getInstance(getApplicationContext()).log("AppSettings: paused " + paused + " plugged_in_delay " + pluggedInDelay + " battery " + batteryDelay);
        boolean useForeground = shouldStartForeground(paused, pluggedInDelay, batteryDelay);
        if (useForeground) {
            Log.d("StartForeground", "Calling start");
            startForeground();
        } else {
            stopForeground();
        }
        if (shouldUseWorkManager(useForeground, paused, pluggedInDelay, batteryDelay)) {
            checkForNotifications(getApplicationContext());
            startWorkManagers(pluggedInDelay, batteryDelay);
        } else {
            cancelWork();
        }
    }

    private void cancelWork() {
        WorkManager workManager = WorkManager.getInstance(getApplicationContext());
        workManager.cancelUniqueWork("Power");
        workManager.cancelUniqueWork("Battery");
        WorkManager.getInstance(getApplicationContext()).pruneWork();
    }

    private void startWorkManagers(int pluggedInDelay, int batteryDelay) {
        if (pluggedInDelay >= 15 * MINUTE_IN_MILLIS) {
            PeriodicWorkRequest workRequest = new PeriodicWorkRequest.Builder(PowerNotificationUpdater.class, pluggedInDelay, TimeUnit.MILLISECONDS)
                    .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresCharging(true).build())
                    .build();
            WorkManager.getInstance(getApplicationContext()).enqueueUniquePeriodicWork("Power", ExistingPeriodicWorkPolicy.REPLACE, workRequest);
            WorkManager.getInstance(getApplicationContext()).pruneWork();
            Logger.getInstance(getApplicationContext()).log("WMNS plugged in delay enqued");
        } else {
            WorkManager.getInstance(getApplicationContext()).cancelUniqueWork("Power");
        }
        if (batteryDelay >= 15 * MINUTE_IN_MILLIS) {
            PeriodicWorkRequest workRequest = new PeriodicWorkRequest.Builder(BatteryNotificationUpdater.class, batteryDelay, TimeUnit.MILLISECONDS)
                    .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresCharging(false).build())
                    .build();
            WorkManager.getInstance(getApplicationContext()).enqueueUniquePeriodicWork("Battery", ExistingPeriodicWorkPolicy.REPLACE, workRequest);
            WorkManager.getInstance(getApplicationContext()).pruneWork();
            Logger.getInstance(getApplicationContext()).log("WMNS battery delay enqued");
        } else {
            WorkManager.getInstance(getApplicationContext()).cancelUniqueWork("Battery");
        }
    }

    private boolean shouldUseWorkManager(boolean useForeground, boolean paused, int pluggedInDelay, int batteryDelay) {
        if (paused || useForeground) {
            return false;
        }
        return (pluggedInDelay + batteryDelay > 0);
    }
}
