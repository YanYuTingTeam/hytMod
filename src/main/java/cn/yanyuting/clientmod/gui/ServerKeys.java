package cn.yanyuting.clientmod.gui;

import net.minecraft.network.PacketBuffer;

import java.util.function.IntPredicate;

final class ServerKeys {
    interface Sender {
        void send(long token, int index, int state);
    }

    private final Sender sender;
    private final IntPredicate down;
    private long token;
    private int[][] keys = new int[0][];
    private byte[] active = new byte[0];

    ServerKeys(IntPredicate down, Sender sender) {
        this.down = down;
        this.sender = sender;
    }

    void clear() {
        keys = new int[0][];
        active = new byte[0];
    }

    void receive(PacketBuffer in) {
        long next = in.readLong();
        int count = in.readUnsignedByte();
        if (count > 64) return;
        int[][] table = new int[count][];
        for (int i = 0; i < count; i++) {
            int length = in.readUnsignedByte();
            if (length < 1 || length > 4) return;
            int[] chord = table[i] = new int[length];
            for (int j = 0; j < length; j++) {
                int code = in.readUnsignedShort();
                if (code < 1 || (code > 255 && (code < 1000 || code > 1002))) return;
                chord[j] = code;
            }
        }
        if (in.isReadable()) return;
        token = next;
        keys = table;
        active = new byte[count];
    }

    private boolean held(int[] chord, int length) {
        for (int i = 0; i < length; i++) if (!down.test(chord[i])) return false;
        return true;
    }

    void input(int code, boolean pressed) {
        int best = -1;
        for (int i = 0; i < keys.length; i++) {
            int[] chord = keys[i];
            if (!pressed) {
                if (active[i] == 0) continue;
                for (int part : chord) {
                    if (part != code) continue;
                    release(i);
                    break;
                }
                continue;
            }
            if (chord[chord.length - 1] != code) continue;
            if (active[i] != 0) return;
            if ((best < 0 || chord.length > keys[best].length) && held(chord, chord.length - 1))
                best = i;
        }
        if (best >= 0) {
            active[best] = 1;
            sender.send(token, best, 1);
        }
    }

    void tick(boolean playing, int ticks) {
        for (int i = 0; i < keys.length; i++) {
            if (active[i] == 0) continue;
            if (!held(keys[i], keys[i].length)) release(i);
            else if (!playing && active[i] == 1) {
                // 打开菜单只停止长按, 由实际松键触发 onKeyUp.
                active[i] = 3;
                sender.send(token, i, 3);
            } else if (ticks % 10 == 0) sender.send(token, i, 2);
        }
    }

    private void release(int index) {
        active[index] = 0;
        sender.send(token, index, 0);
    }
}
