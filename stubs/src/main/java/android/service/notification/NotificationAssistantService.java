package android.service.notification;

/** Stub of the @SystemApi class; real one is on the device bootclasspath. */
public abstract class NotificationAssistantService extends NotificationListenerService {
    public abstract Adjustment onNotificationEnqueued(StatusBarNotification sbn);

    public void onNotificationSnoozedUntilContext(StatusBarNotification sbn, String criterion) {}

    public final void adjustNotification(Adjustment adjustment) {
        throw new RuntimeException("stub");
    }
}
