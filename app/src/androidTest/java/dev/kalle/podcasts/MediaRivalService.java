package dev.kalle.podcasts;

import android.app.*;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.IBinder;
import java.io.*;

/** A separate test APK UID that really plays audio and then rests. */
public class MediaRivalService extends Service {
    private MediaSession session;
    private MediaPlayer audio;
    private static void le(DataOutputStream out, int value, int bytes) throws IOException {
        for (int i = 0; i < bytes; i++) out.writeByte(value >>> (8 * i));
    }
    private void state(int value, long position) {
        session.setPlaybackState(new PlaybackState.Builder().setState(value, position, value == PlaybackState.STATE_PLAYING ? 1f : 0f)
            .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE).build());
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String channel = "media-rival-check";
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(channel, "Media routing check", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, channel).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Media rival test").build());
        if (session != null) session.release();
        session = new MediaSession(this, "Resting video fixture");
        session.setCallback(new MediaSession.Callback() { @Override public void onPlay() { state(PlaybackState.STATE_PLAYING, 0); } });
        session.setActive(true);
        File file = new File(getCacheDir(), "rival.wav");
        try {
            try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file))) {
                out.writeBytes("RIFF"); le(out, 32036, 4); out.writeBytes("WAVEfmt "); le(out, 16, 4);
                le(out, 1, 2); le(out, 1, 2); le(out, 8000, 4); le(out, 16000, 4); le(out, 2, 2); le(out, 16, 2);
                out.writeBytes("data"); le(out, 32000, 4); out.write(new byte[32000]);
            }
            if (audio != null) audio.release();
            audio = new MediaPlayer();
            audio.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build());
            audio.setDataSource(file.getPath()); audio.prepare();
            audio.setOnCompletionListener(mp -> state(PlaybackState.STATE_PAUSED, 2000));
            state(PlaybackState.STATE_PLAYING, 0); audio.start();
        } catch (IOException error) { throw new IllegalStateException(error); }
        return START_NOT_STICKY;
    }
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onDestroy() { if (audio != null) audio.release(); if (session != null) session.release(); super.onDestroy(); }
}
