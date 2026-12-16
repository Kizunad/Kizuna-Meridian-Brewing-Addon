package dev.kizuna.meridian.brewing.server.alchemy;

import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;

/**
 * 服丹给永久成长走的口子。正式实现转给 Human 的 {@code HumanGrowth.grant}（来源记丹、sourceId 记丹方），
 * 本仓不存成长量；Human 的接口合进主线以前，测试用假实现联调。
 */
public interface PillGrowthPort {
    /** 这张丹方（sourceId）在这一项上已经累计给过多少，用来判丹方上限。 */
    double granted(BodySnapshot body, PillGrowth.Target target, String sourceId);

    /**
     * 给一项成长，把要提交的改动加进 {@code activity}，提交与否由调用方定。
     * 成长账是整份覆盖写的，所以同一次活动里连给几项时，下一项要基于上一项返回的 {@code body} 再算，
     * 最后一次写进 activity 的那份账已经含前面几项。
     */
    Grant grant(BodySnapshot body, BodyActivity.Builder activity, PillGrowth.Target target, String sourceId,
                double amount);

    /** 截到上限后实际给的量（可能是 0），和记上这一项以后的身体。 */
    record Grant(double granted, BodySnapshot body) {
    }
}
