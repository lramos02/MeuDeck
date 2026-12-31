package br.ramos.meudeck;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Notificação fixa que pede ao Android para não fechar os jogos em segundo plano. */
public class Ligado extends Service {
    private PowerManager.WakeLock trava;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("ligado", "Jogos rodando", NotificationManager.IMPORTANCE_LOW));
        PendingIntent abrir = PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent fechar = PendingIntent.getActivity(this, 2,
                new Intent(this, MainActivity.class).setAction(MainActivity.FECHAR), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "ligado")
                .setSmallIcon(R.drawable.aviso)
                .setContentTitle("MeuDeck está rodando")
                .setContentText("Seus jogos continuam em segundo plano")
                .setContentIntent(abrir)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Fechar tudo", fechar).build())
                .build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);
        if (trava == null) {
            trava = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "meudeck:jogos");
            trava.acquire();
        }
        return START_NOT_STICKY;
    }

    @Override public void onTaskRemoved(Intent i) { stopSelf(); }

    @Override public void onDestroy() {
        if (trava != null && trava.isHeld()) trava.release();
        super.onDestroy();
    }
}
