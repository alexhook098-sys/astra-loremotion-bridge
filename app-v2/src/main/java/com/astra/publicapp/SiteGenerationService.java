package com.astra.publicapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import java.util.List;

/**
 * Process-level coordinator for durable generation task state.
 *
 * Important: this service deliberately does not own or create WebViews. Android WebView
 * instances remain attached to the host Activity in the current architecture. The service
 * keeps task identity/state alive and exposes a safe reconciliation boundary; provider
 * observation must be reattached by a live browser host before a task can be completed.
 */
public final class SiteGenerationService extends Service {
    private static final String CHANNEL_ID = "astra_generation_tasks";
    private static final int NOTIFICATION_ID = 8371;

    private static final String ACTION_TRACK = "com.astra.publicapp.action.TRACK_SITE_TASK";
    private static final String ACTION_STATE = "com.astra.publicapp.action.UPDATE_SITE_TASK";
    private static final String ACTION_COMPLETE = "com.astra.publicapp.action.COMPLETE_SITE_TASK";
    private static final String ACTION_FAIL = "com.astra.publicapp.action.FAIL_SITE_TASK";
    private static final String ACTION_PROVIDER_ID = "com.astra.publicapp.action.SET_PROVIDER_TASK_ID";

    private static final String EXTRA_ID = "task_id";
    private static final String EXTRA_SITE = "site_id";
    private static final String EXTRA_PROMPT = "task_prompt";
    private static final String EXTRA_PROVIDER_ID = "provider_task_id";
    private static final String EXTRA_STATE = "task_state";
    private static final String EXTRA_MESSAGE = "task_message";
    private static final String EXTRA_RESULT = "task_result";

    private SiteTaskStore store;

    public static void track(Context context, SiteTask task) {
        if (task == null) return;
        Intent intent = base(context, ACTION_TRACK)
                .putExtra(EXTRA_ID, task.id)
                .putExtra(EXTRA_SITE, task.siteId)
                .putExtra(EXTRA_PROMPT, task.prompt)
                .putExtra(EXTRA_PROVIDER_ID, task.providerTaskId)
                .putExtra(EXTRA_STATE, task.state.name());
        start(context, intent);
    }

    public static void update(Context context, String taskId, SiteTask.State state, String message) {
        if (taskId == null || state == null) return;
        Intent intent = base(context, ACTION_STATE)
                .putExtra(EXTRA_ID, taskId)
                .putExtra(EXTRA_STATE, state.name())
                .putExtra(EXTRA_MESSAGE, message);
        start(context, intent);
    }

    public static void providerTaskId(Context context, String taskId, String providerTaskId) {
        if (taskId == null || providerTaskId == null || providerTaskId.trim().isEmpty()) return;
        Intent intent = base(context, ACTION_PROVIDER_ID)
                .putExtra(EXTRA_ID, taskId)
                .putExtra(EXTRA_PROVIDER_ID, providerTaskId);
        start(context, intent);
    }

    public static void complete(Context context, String taskId, String resultUri) {
        if (taskId == null) return;
        Intent intent = base(context, ACTION_COMPLETE)
                .putExtra(EXTRA_ID, taskId)
                .putExtra(EXTRA_RESULT, resultUri);
        start(context, intent);
    }

    public static void fail(Context context, String taskId, String message) {
        if (taskId == null) return;
        Intent intent = base(context, ACTION_FAIL)
                .putExtra(EXTRA_ID, taskId)
                .putExtra(EXTRA_MESSAGE, message);
        start(context, intent);
    }

    private static Intent base(Context context, String action) {
        return new Intent(context, SiteGenerationService.class).setAction(action);
    }

    private static void start(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(intent);
        else app.startService(intent);
    }

    @Override public void onCreate() {
        super.onCreate();
        store = new SiteTaskStore(getApplicationContext());
        createNotificationChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        // Promote immediately: Android requires a foreground notification shortly after start.
        startForegroundCompat(buildNotification("Подготавливаю состояние задач ASTRA"));
        if (intent == null) {
            reconcileAfterProcessRestart();
            refreshNotification();
            return START_STICKY;
        }

        String action = intent.getAction();
        String id = intent.getStringExtra(EXTRA_ID);
        if (ACTION_TRACK.equals(action)) {
            long now = System.currentTimeMillis();
            SiteTask task = new SiteTask(id, intent.getStringExtra(EXTRA_SITE),
                    intent.getStringExtra(EXTRA_PROMPT), intent.getStringExtra(EXTRA_PROVIDER_ID),
                    parseState(intent.getStringExtra(EXTRA_STATE)), now, now, null, null);
            store.save(task);
        } else if (ACTION_STATE.equals(action)) {
            SiteTask task = id == null ? null : store.get(id);
            if (task != null) store.update(id, task.withState(
                    parseState(intent.getStringExtra(EXTRA_STATE)), intent.getStringExtra(EXTRA_MESSAGE)));
        } else if (ACTION_PROVIDER_ID.equals(action)) {
            SiteTask task = id == null ? null : store.get(id);
            String providerId = intent.getStringExtra(EXTRA_PROVIDER_ID);
            if (task != null && providerId != null && !providerId.trim().isEmpty()) {
                store.update(id, task.withProviderTaskId(providerId));
            }
        } else if (ACTION_COMPLETE.equals(action)) {
            SiteTask task = id == null ? null : store.get(id);
            if (task != null) store.update(id, task.withResult(intent.getStringExtra(EXTRA_RESULT)));
        } else if (ACTION_FAIL.equals(action)) {
            SiteTask task = id == null ? null : store.get(id);
            if (task != null) store.update(id, task.withState(SiteTask.State.FAILED,
                    intent.getStringExtra(EXTRA_MESSAGE)));
        }

        refreshNotification();
        return START_STICKY;
    }

    private void reconcileAfterProcessRestart() {
        List<SiteTask> pending = store.recoverable();
        for (SiteTask task : pending) {
            if (task.providerTaskId == null || task.providerTaskId.trim().isEmpty()) {
                store.update(task.id, task.withState(SiteTask.State.NEEDS_RECONCILIATION,
                        "Приложение прервалось до сохранения ID задачи сайта. Повторная отправка запрещена."));
            } else {
                store.update(task.id, task.withState(SiteTask.State.GENERATING,
                        "ID задачи сохранён. Ожидает повторного подключения браузера сайта."));
            }
        }
    }

    private SiteTask.State parseState(String value) {
        try { return SiteTask.State.valueOf(value); }
        catch (Exception ignored) { return SiteTask.State.NEEDS_RECONCILIATION; }
    }

    private void refreshNotification() {
        List<SiteTask> pending = store.recoverable();
        if (pending.isEmpty()) {
            stopForeground(true);
            stopSelf();
            return;
        }
        SiteTask task = pending.get(0);
        String site = task.siteId == null ? "сайт" : task.siteId;
        String text;
        if (task.state == SiteTask.State.NEEDS_RECONCILIATION) {
            text = "Нужно сверить незавершённую задачу: " + site;
        } else if (task.providerTaskId != null) {
            text = "Задача " + site + " сохранена; ждёт подключения наблюдателя";
        } else {
            text = "Подготовка задачи " + site;
        }
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(text));
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 8371, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("ASTRA · Фоновая задача")
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(pending)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                "Фоновые задачи ASTRA", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Состояние генерации и загрузки из подключённых сайтов");
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
