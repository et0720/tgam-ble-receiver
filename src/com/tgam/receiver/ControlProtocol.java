package com.tgam.receiver;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** CRLF stream decoder. BLE notifications can divide a line or a UTF-8 name. */
public final class ControlProtocol {
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

    public void reset() { buffer.reset(); }

    public List<String> feed(byte[] bytes) {
        List<String> lines = new ArrayList<>();
        if (bytes == null) return lines;
        for (byte value : bytes) {
            if (value == '\n') {
                String line = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
                buffer.reset();
                if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
                if (!line.isEmpty()) lines.add(line);
            } else {
                if (buffer.size() >= 4096) {
                    buffer.reset();
                    throw new IllegalArgumentException("控制回复超长，请重新连接");
                }
                buffer.write(value);
            }
        }
        return lines;
    }

    public static final class Device {
        public final int index;
        public final String address, name;
        public final int rssi;
        private Device(int index, String address, int rssi, String name) {
            this.index = index; this.address = address; this.rssi = rssi; this.name = name;
        }
    }

    public static Device device(String line) {
        if (!line.startsWith("+DEV:")) throw new IllegalArgumentException("设备回复格式错误");
        int equals = line.indexOf('=');
        String[] fields = line.substring(equals + 1).split(",", 3);
        if (equals < 6 || fields.length != 3 || !fields[0].matches("[0-9A-Fa-f]{12}") ||
                !fields[1].startsWith("rssi:")) throw new IllegalArgumentException("设备回复格式错误");
        int index = Integer.parseInt(line.substring(5, equals));
        if (index < 1) throw new IllegalArgumentException("设备序号错误");
        return new Device(index, fields[0], Integer.parseInt(fields[1].substring(5)), fields[2]);
    }

    public static final class Peer {
        public final int slot, state;
        public final String role, address;
        public final boolean ready;
        private Peer(int slot, String role, boolean ready, String address, int state) {
            this.slot = slot; this.role = role; this.ready = ready;
            this.address = address; this.state = state;
        }
    }

    public static Peer peer(String line) {
        if (!line.startsWith("+PEER:")) throw new IllegalArgumentException("连接回复格式错误");
        String[] fields = line.substring(6).split(",", -1);
        if (fields.length != 5) throw new IllegalArgumentException("连接回复格式错误");
        int slot = Integer.parseInt(fields[0]);
        if (slot < 1 || slot > 3 || !(fields[1].equals("central") ||
                fields[1].equals("peripheral") || fields[1].equals("idle")) ||
                !(fields[2].equals("0") || fields[2].equals("1"))) {
            throw new IllegalArgumentException("连接字段错误");
        }
        return new Peer(slot, fields[1], fields[2].equals("1"), fields[3], Integer.parseInt(fields[4]));
    }
}
