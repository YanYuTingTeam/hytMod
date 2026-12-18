package cn.yanyuting.clientmod.gui;

import static org.junit.Assert.*;

import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketBuffer;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class UiSubmissionTest {
    private UiLayout layout() {
        PacketBuffer in = new PacketBuffer(Unpooled.buffer());
        try {
            in.writeBoolean(false).writeShort(200).writeShort(100);
            in.writeString("center");
            in.writeInt(0).writeShort(0).writeShort(0).writeBoolean(true).writeInt(0).writeShort(4);
            for (String id : Arrays.asList("name", "g.1", "send", "back")) {
                in.writeString(id.equals("send") || id.equals("back") ? "button" : "input");
                in.writeString(id);
                in.writeShort(0).writeShort(0).writeShort(100).writeShort(20);
                in.writeInt(0).writeInt(0).writeInt(0).writeFloat(1).writeBoolean(false);
                in.writeString("left");
                for (int j = 0; j < 4; j++) in.writeString("");
                in.writeString("center");
                in.writeBoolean(false).writeShort(8).writeByte(0);
            }
            return new UiLayout(42, in, true);
        } finally {
            in.release();
        }
    }

    private void bind(UiLayout ui, int count, int... data) {
        PacketBuffer in = new PacketBuffer(Unpooled.buffer());
        try {
            in.writeShort(count);
            for (int b : data) in.writeByte(b);
            ui.readSubmissions(in);
        } finally {
            in.release();
        }
    }

    @Test
    public void eachClickReadsOnlyItsOwnInputsInServerOrder() {
        UiLayout ui = layout();
        bind(ui, 2, 2, 0, 1, 0, 2, 1, 2, 1, 0);
        for (int mouse = 0; mouse <= 1; mouse++) {
            List<String> read = new ArrayList<>();
            PacketBuffer b = ServerUi.clickPacket(ui, ui.parts[2], mouse, p -> {
                read.add(p.id);
                return p.id.equals("name") ? "你好%a" : "";
            });
            try {
                assertEquals(16, b.readInt());
                assertEquals(42, b.readLong());
                assertEquals("send", b.readString(32));
                assertEquals(mouse, b.readInt());
                assertEquals(mouse + 1, b.readUnsignedByte());
                if (mouse == 1) assertEquals("", b.readString(8));
                assertEquals("你好%a", b.readString(8));
                assertFalse(b.isReadable());
                assertEquals(mouse == 0 ? Arrays.asList("name") : Arrays.asList("g.1", "name"), read);
            } finally {
                b.release();
            }
        }
        assertNull(ServerUi.clickPacket(ui, ui.parts[2], 0, field -> null));
        assertNull(ServerUi.clickPacket(ui, ui.parts[2], 0, field -> "123456789"));
    }

    @Test
    public void unboundButtonAndFreshLayoutKeepLegacyClick() {
        UiLayout ui = layout();
        bind(ui, 1, 2, 0, 1, 0);
        for (UiLayout.Part p : Arrays.asList(ui.parts[3], layout().parts[2])) {
            PacketBuffer b = ServerUi.clickPacket(ui, p, 0, field -> { throw new AssertionError(); });
            try {
                assertEquals(13, b.readInt());
                assertEquals(42, b.readLong());
                assertEquals(p.id, b.readString(32));
                assertEquals(0, b.readInt());
                assertFalse(b.isReadable());
            } finally {
                b.release();
            }
        }
    }

    @Test
    public void invalidTableDoesNotPartiallyReplaceBindings() {
        UiLayout ui = layout();
        bind(ui, 1, 2, 0, 1, 1);
        for (int[] data : new int[][] {{4, 0, 1, 1}, {1, 0, 1, 0}, {2, 2, 1, 0}, {2, 0, 0},
                {2, 0, 17}, {2, 0, 1, 2}, {2, 0, 1, 4}, {2, 0, 2, 0, 0}, {2, 0, 1, 0, 1}})
            assertThrows(IllegalArgumentException.class, () -> bind(ui, 1, data));
        assertThrows(IllegalArgumentException.class, () -> bind(ui, 2, 2, 0, 1, 0, 2, 0, 1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> bind(ui, 1, 2, 0, 1));
        assertArrayEquals(new UiLayout.Part[] {ui.parts[1]}, ui.parts[2].leftInputs);
        bind(ui, 1, 2, 1, 1, 0);
        assertNull(ui.parts[2].leftInputs);
        assertArrayEquals(new UiLayout.Part[] {ui.parts[0]}, ui.parts[2].rightInputs);
    }
}
