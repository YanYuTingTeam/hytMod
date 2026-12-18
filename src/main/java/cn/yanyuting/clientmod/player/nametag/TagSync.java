package cn.yanyuting.clientmod.player.nametag;

/** 名牌订阅独立于 GUI. 同世界重生或从旁观恢复时只补订阅, 不清空仍然有效的数据. */
final class TagSync {
    private Object player;
    private boolean spectator, ready, received;
    private int age;
    private String reason = "world";

    void reset() {
        player = null;
        spectator = false;
        restart("world");
    }

    private void restart(String cause) {
        reason = cause;
        age = 0;
        ready = received = false;
    }

    /** 同维度重生可能只替换本地玩家, 不换 WorldClient. 用对象身份而非 UUID 判断. */
    boolean tick(Object localPlayer, boolean spectating) {
        boolean respawn = player != null && player != localPlayer;
        boolean resumed = spectator && !spectating;
        if (respawn || resumed) restart(resumed ? "spectator-exit" : "respawn");
        player = localPlayer;
        spectator = spectating;
        if (age <= 100) age++;
        return respawn || resumed;
    }

    void ready() {
        if (age >= 5) ready = true;
    }

    void received() {
        received = true;
    }

    boolean request() {
        // ready 只确认通道, 并不表示后续 78 已经到达. 空服也允许无名牌, 不能无限轮询.
        return age == 5 || (age == 30 && (!ready || !received)) || (age == 80 && !ready);
    }

    boolean report() {
        return age == 100;
    }

    String status() {
        return reason + " ready=" + ready + " update=" + received + " spectator=" + spectator;
    }
}
