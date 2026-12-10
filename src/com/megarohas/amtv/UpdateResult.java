package com.megarohas.amtv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.util.Log;

/**
 * The installer's answer to an update (Updater): show its confirmation, or say why it failed.
 * Declared in the manifest with exported="false", so only the system's PendingIntent reaches it.
 */
public final class UpdateResult extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            Log.w(MainActivity.TAG, "update failed: " + status + " " + msg);
            Updater.toast(c, "AMTV: " + (msg != null ? msg : "update failed (" + status + ")"));
        }
    }
}
