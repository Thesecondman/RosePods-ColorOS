package dev.rosepods.coloros;

record Battery(int overall, int left, int right, int box, int chargingMask) {
    static final Battery UNKNOWN = new Battery(-1, -1, -1, -1, 0);

    Battery withOverall(int level) {
        return new Battery(level, left, right, box, chargingMask);
    }

    boolean hasParts() {
        return left >= 0 || right >= 0 || box >= 0;
    }

    int earLevel() {
        if (left < 0) return right;
        if (right < 0) return left;
        return Math.min(left, right);
    }

    String display() {
        if (hasParts()) return "左耳 " + text(left) + "  右耳 " + text(right) + "  充电盒 " + text(box);
        return overall >= 0 ? "耳机电量 " + text(overall) : "已连接";
    }

    private static String text(int level) {
        return level < 0 ? "—" : level + "%";
    }
}
