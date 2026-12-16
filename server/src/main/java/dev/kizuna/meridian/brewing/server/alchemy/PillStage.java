package dev.kizuna.meridian.brewing.server.alchemy;

/** 一炉丹按先后走的三段火：文火起丹、武火凝丹、封炉温养。开炉取丹是动作，不算一段。 */
public enum PillStage {
    GENTLE_FIRE("gentle_fire"),
    STRONG_FIRE("strong_fire"),
    TEMPERING("tempering");

    private final String path;

    PillStage(String path) {
        this.path = path;
    }

    /** 丹方数据里这一段的键名。 */
    public String path() {
        return path;
    }
}
