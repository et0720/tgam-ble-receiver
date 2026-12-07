package com.tgam.receiver;

import android.app.Activity;
import android.bluetooth.*;
import android.graphics.Color;
import android.os.Handler;
import android.view.View;
import android.widget.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** All methods run on the activity's main thread. One ATT operation at a time. */
public final class DongleControl extends LinearLayout {
    public static final UUID SERVICE = UUID.fromString("6e400010-b5a3-f393-e0a9-e50e24dcca9e");
    public static final UUID CONTROL = UUID.fromString("6e400011-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private final Handler handler;
    private final TextView message, log;
    private final Button scan, refresh;
    private final LinearLayout devices, links;
    private final ControlProtocol decoder = new ControlProtocol();
    private final Map<Integer, ControlProtocol.Device> discovered = new LinkedHashMap<>();
    private final Map<Integer, ControlProtocol.Peer> peers = new TreeMap<>();
    private final ArrayDeque<String> commands = new ArrayDeque<>();
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic characteristic;
    private boolean available, scanning, scanFinished, writePending;
    private String active;
    private boolean terminalReceived;
    private final Runnable timeout = () -> disable("控制回复超时，请重新连接 dongle");
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!available) return;
            if (active == null && commands.isEmpty()) enqueue("AT+LINKS");
            handler.postDelayed(this, 2500);
        }
    };

    public DongleControl(Activity activity, Handler handler) {
        super(activity); this.handler = handler; setOrientation(VERTICAL);
        addView(label("Dongle 下游设备控制", 18));
        message = label("连接 dongle 后可扫描和管理下游设备", 14); addView(message);
        LinearLayout actions = new LinearLayout(activity); addView(actions);
        scan = action("Dongle 扫描", view -> startScan());
        refresh = action("刷新连接", view -> enqueue("AT+LINKS"));
        actions.addView(scan, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        actions.addView(refresh, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        devices = new LinearLayout(activity); devices.setOrientation(VERTICAL); addView(devices);
        links = new LinearLayout(activity); links.setOrientation(VERTICAL); addView(links);
        log = label("", 12); addView(log);
        render();
    }

    private TextView label(String text, int size) {
        TextView view = new TextView(getContext()); view.setText(text); view.setTextSize(size);
        view.setTextColor(Color.rgb(221,233,245)); view.setPadding(0,8,0,8); return view;
    }
    private Button action(String text, View.OnClickListener click) {
        Button view = new Button(getContext()); view.setText(text); view.setOnClickListener(click); return view;
    }

    /** Called after the EEG CCC write has completed. */
    public void subscribe(BluetoothGatt connection) {
        reset(); gatt = connection;
        BluetoothGattService service = gatt.getService(SERVICE);
        characteristic = service == null ? null : service.getCharacteristic(CONTROL);
        BluetoothGattDescriptor descriptor = characteristic == null ? null : characteristic.getDescriptor(CCC);
        if (descriptor == null || (characteristic.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) == 0) {
            message.setText("当前固件不支持远程控制，请更新 dongle 固件"); return;
        }
        try {
            if (!gatt.setCharacteristicNotification(characteristic, true)) {
                disable("控制通知开启失败"); return;
            }
            descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            if (!gatt.writeDescriptor(descriptor)) { disable("控制订阅写入失败"); return; }
            message.setText("正在开启 dongle 控制通道…");
            handler.postDelayed(timeout, 10000);
        } catch (SecurityException error) { disable("蓝牙权限不足"); }
    }

    public void descriptorWritten(BluetoothGatt connection, int status) {
        if (connection != gatt) return;
        handler.removeCallbacks(timeout);
        if (status != BluetoothGatt.GATT_SUCCESS) { disable("控制订阅失败 " + status); return; }
        available = true; message.setText("可扫描下游设备；手机连接占用 1 个槽位");
        render(); enqueue("AT+LINKS"); handler.postDelayed(poll, 2500);
    }

    public void reset() {
        handler.removeCallbacks(timeout); handler.removeCallbacks(poll);
        gatt = null; characteristic = null; available = scanning = scanFinished = writePending = false;
        active = null; terminalReceived = false; commands.clear(); decoder.reset(); discovered.clear(); peers.clear();
        message.setText("连接 dongle 后可扫描和管理下游设备"); log.setText(""); render();
    }

    private void disable(String reason) {
        available = false; scanning = false; commands.clear(); active = null; writePending = false;
        handler.removeCallbacks(timeout); handler.removeCallbacks(poll);
        message.setText(reason); render();
    }

    private void startScan() {
        if (!available || active != null) return;
        discovered.clear(); scanFinished = false; scanning = true;
        message.setText("准备扫描下游设备…");
        commands.add("AT+CONMODE=1"); commands.add("AT+ROLE=2"); commands.add("AT+SCAN");
        sendNext();
    }

    private void enqueue(String command) {
        if (!available || active != null) return;
        commands.add(command); sendNext();
    }

    private void sendNext() {
        if (!available || active != null || commands.isEmpty()) { render(); return; }
        active = commands.remove(); terminalReceived = false; writePending = true;
        byte[] bytes = (active + "\r\n").getBytes(StandardCharsets.US_ASCII);
        characteristic.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        characteristic.setValue(bytes);
        try {
            if (!gatt.writeCharacteristic(characteristic)) { disable("控制指令发送失败，请重连"); return; }
        } catch (SecurityException error) { disable("蓝牙权限不足"); return; }
        handler.removeCallbacks(timeout); handler.postDelayed(timeout, 20000); render();
    }

    public void written(BluetoothGatt connection, int status) {
        if (connection != gatt || active == null) return;
        writePending = false;
        if (status != BluetoothGatt.GATT_SUCCESS) {
            disable("控制指令被拒绝 " + status + "，请确认没有其他手机占用控制通道"); return;
        }
        finishIfComplete();
    }

    private void finishIfComplete() {
        if (!terminalReceived || writePending) return;
        handler.removeCallbacks(timeout); active = null;
        sendNext();
    }

    public void receive(BluetoothGatt connection, byte[] bytes) {
        if (connection != gatt || !available) return;
        try {
            for (String line : decoder.feed(bytes)) process(line);
        } catch (IllegalArgumentException error) { disable(error.getMessage()); }
    }

    private void process(String line) {
        if (line.startsWith("+DEV:")) {
            ControlProtocol.Device device = ControlProtocol.device(line); discovered.put(device.index, device);
        } else if (line.startsWith("+PEER:")) {
            ControlProtocol.Peer peer = ControlProtocol.peer(line); peers.put(peer.slot, peer);
        } else if (line.equals("OK+SCANS")) {
            message.setText("Dongle 正在扫描…");
        } else if (line.equals("OK+SCANE")) {
            scanning = false; scanFinished = true;
            message.setText("扫描完成，发现 " + discovered.size() + " 个设备，点击连接");
        } else if (line.startsWith("ERROR")) {
            commands.clear(); scanning = false;
            message.setText("Dongle 返回 " + line + "，可重新扫描或刷新连接");
        } else if (line.startsWith("OK+S_CONN=")) {
            message.setText("连接请求已提交，等待下游设备就绪…");
        } else if (line.startsWith("+CONNECTED=")) {
            message.setText("下游连接已就绪，槽位 " + line.substring(line.indexOf('=') + 1));
        } else if (line.startsWith("+DISCONNECTED=")) {
            message.setText("连接已断开，槽位 " + line.substring(line.indexOf('=') + 1));
        } else if (line.startsWith("+GATTERROR=")) {
            message.setText("下游服务发现或订阅失败，槽位 " + line.substring(line.indexOf('=') + 1));
        }
        if (!line.startsWith("+PEER:") && !line.equals("OK")) {
            String previous = log.getText().toString();
            String updated = previous + line + "\n";
            if (updated.length() > 1000) updated = updated.substring(updated.length() - 1000);
            log.setText(updated);
        }
        boolean terminal = line.equals("OK") || line.startsWith("ERROR") ||
                line.equals("OK+SCANE") || line.startsWith("OK+S_CONN=");
        if (terminal && active != null) { terminalReceived = true; finishIfComplete(); }
        render();
    }

    private void render() {
        boolean idle = available && active == null && commands.isEmpty();
        scan.setEnabled(idle); refresh.setEnabled(idle);
        devices.removeAllViews();
        for (ControlProtocol.Device device : discovered.values()) {
            Button connect = action((device.name.isEmpty() ? "未命名设备" : device.name) + "\n" +
                    device.address + "  " + device.rssi + " dBm · 连接", view -> enqueue("AT+CONN=" + device.index));
            connect.setEnabled(idle && scanFinished && !scanning); devices.addView(connect);
        }
        links.removeAllViews();
        for (ControlProtocol.Peer peer : peers.values()) {
            if (peer.role.equals("central")) {
                String[] states = {"空闲", "正在连接", "发现服务", "开启通知", "已连接", "服务异常", "正在断开"};
                String state = peer.state >= 0 && peer.state < states.length ? states[peer.state] : "状态未知";
                Button disconnect = action("槽位 " + peer.slot + " · " + (peer.ready ? "已就绪" : state) +
                        "\n" + peer.address + " · 断开下游", view -> enqueue("AT+DISC=" + peer.slot));
                disconnect.setEnabled(idle); links.addView(disconnect);
            } else {
                links.addView(label("槽位 " + peer.slot + " · " + (peer.role.equals("idle") ? "空闲" : "手机/上游连接"), 13));
            }
        }
    }
}
