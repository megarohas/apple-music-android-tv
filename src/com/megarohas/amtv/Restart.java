package com.megarohas.amtv;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Process;

/**
 * Starts the app over in a fresh process, for a profile switch: a WebView's data directory can be
 * chosen only once per process. Runs in its own process (":restart"), so it can kill the main one,
 * then opens MainActivity again and goes away itself.
 */
public class Restart extends Activity {
    static final String EXTRA_PID = "pid", EXTRA_ASK = "ask";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int pid = getIntent().getIntExtra(EXTRA_PID, -1);
        if (pid > 0 && pid != Process.myPid()) Process.killProcess(pid);
        startActivity(new Intent(this, MainActivity.class)
                .putExtra(MainActivity.EXTRA_PROFILE_CHOSEN, !getIntent().getBooleanExtra(EXTRA_ASK, false))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
        Process.killProcess(Process.myPid());
    }
}
