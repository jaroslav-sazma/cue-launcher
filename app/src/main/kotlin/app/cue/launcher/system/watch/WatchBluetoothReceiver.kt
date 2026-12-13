package app.cue.launcher.system.watch

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.cue.launcher.system.deliverAsync

// Declared disabled; WatchWakes enables it only while a connected watch shows a bt_connected
// scenario. A broadcast for a device those scenarios do not name ends before anything is built;
// any other is one short step: the watch's content measured and put again.
class WatchBluetoothReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        val address = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)?.address
        if (!watchBluetoothAdmits(context, address)) return
        deliverAsync(context) { graph -> graph.watchMirror.publish(WatchTrigger.WAKE) }
    }

    private companion object {
        val ACTIONS = setOf(
            BluetoothDevice.ACTION_ACL_CONNECTED,
            BluetoothDevice.ACTION_ACL_DISCONNECTED,
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
        )
    }
}
