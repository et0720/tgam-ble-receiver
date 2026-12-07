import com.tgam.receiver.ControlProtocol;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class ControlProtocolTest {
    static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    public static void main(String[] args) {
        String deviceLine = "+DEV:12=AABBCCDDEEFF,rssi:-42,脑电,测试";
        String input = "OK+SCANS\r\n" + deviceLine + "\r\nOK+SCANE\r\n";
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
        for (int split = 0; split <= bytes.length; split++) {
            ControlProtocol parser = new ControlProtocol();
            List<String> lines = new ArrayList<>(parser.feed(Arrays.copyOfRange(bytes, 0, split)));
            lines.addAll(parser.feed(Arrays.copyOfRange(bytes, split, bytes.length)));
            check(lines.equals(Arrays.asList("OK+SCANS", deviceLine, "OK+SCANE")));
        }
        ControlProtocol.Device device = ControlProtocol.device(deviceLine);
        check(device.index == 12 && device.rssi == -42 && device.name.equals("脑电,测试"));
        ControlProtocol.Peer peer = ControlProtocol.peer("+PEER:2,central,1,AA:BB:CC:DD:EE:FF (random),4");
        check(peer.slot == 2 && peer.ready && peer.role.equals("central"));
        ControlProtocol parser = new ControlProtocol();
        parser.feed("OLD".getBytes(StandardCharsets.UTF_8)); parser.reset();
        check(parser.feed("OK\r\n".getBytes(StandardCharsets.UTF_8)).equals(Arrays.asList("OK")));
        try { ControlProtocol.device("+DEV:0=bad,rssi:0,x"); throw new AssertionError(); }
        catch (IllegalArgumentException expected) { }
        try { ControlProtocol.peer("+PEER:4,central,1,x,4"); throw new AssertionError(); }
        catch (IllegalArgumentException expected) { }
        try { parser.feed(new byte[4097]); throw new AssertionError(); }
        catch (IllegalArgumentException expected) { }
        System.out.println("Control protocol tests PASS: fragmentation, UTF-8, peers, reset, invalid input");
    }
}
