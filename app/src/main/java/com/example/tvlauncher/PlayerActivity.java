package com.example.tvlauncher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.VideoView;
import android.widget.Toast;

public class PlayerActivity extends Activity {

    private VideoView videoView;
    private boolean prepared = false;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if ("com.example.tvlauncher.STOP".equals(action)) {
                finish();
            } else if ("com.example.tvlauncher.PAUSE".equals(action)) {
                if (prepared && videoView.isPlaying()) videoView.pause();
            } else if ("com.example.tvlauncher.VOLUME".equals(action)) {
                int v = intent.getIntExtra("volume", -1);
                if (v >= 0) {
                    AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                    int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.min(v * max / 100, max), 0);
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        videoView = new VideoView(this);
        setContentView(videoView);

        String url = getIntent().getStringExtra("url");
        if (url == null || url.length() == 0) {
            Toast.makeText(this, "没有收到播放地址", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        videoView.setVideoURI(Uri.parse(url));
        videoView.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                prepared = true;
                videoView.start();
            }
        });
        videoView.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                Toast.makeText(PlayerActivity.this, "视频播放失败，格式可能不受支持", Toast.LENGTH_LONG).show();
                return false;
            }
        });
        videoView.requestFocus();

        IntentFilter filter = new IntentFilter();
        filter.addAction("com.example.tvlauncher.STOP");
        filter.addAction("com.example.tvlauncher.PAUSE");
        filter.addAction("com.example.tvlauncher.VOLUME");
        registerReceiver(receiver, filter);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            if (prepared) {
                if (videoView.isPlaying()) videoView.pause();
                else videoView.start();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(receiver); } catch (Exception ignored) {}
        if (videoView != null && videoView.isPlaying()) videoView.stopPlayback();
        super.onDestroy();
    }
}
