package dev.kizuna.meridian.brewing.server.alchemy;

import com.google.protobuf.Any;
import com.google.protobuf.InvalidProtocolBufferException;
import dev.kizuna.meridian.brewing.protocol.pb.PillRecipeMessages.PillRecipeBook;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import java.util.Collection;
import java.util.Collections;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * 读过的丹方记在身体的 addon_progress 里，和药方账本分开。
 * 丹方来自数据包，所以账本只认 ID 格式，不认「现在有没有这张丹方」：删掉的丹方 ID 原样留着。
 */
public final class PillKnowledge {
    public static final String PROGRESS_KEY = "meridian_brewing:pill_recipes";
    public static final int SCHEMA_VERSION = 1;

    private PillKnowledge() {
    }

    public static SortedSet<String> read(BodySnapshot body) {
        // 没有这一项（含 0.1.1 存档）就是一张没读过；解不开、版本不对、ID 坏了或重复都是存档损坏。
        Any stored = body.getAddonProgressMap().get(PROGRESS_KEY);
        var known = new TreeSet<String>();
        if (stored == null) {
            return Collections.unmodifiableSortedSet(known);
        }
        PillRecipeBook book;
        try {
            book = stored.unpack(PillRecipeBook.class);
        } catch (InvalidProtocolBufferException invalid) {
            throw new IllegalArgumentException("丹方进度损坏", invalid);
        }
        if (book.getSchemaVersion() != SCHEMA_VERSION) {
            throw new IllegalArgumentException("不支持的丹方进度版本：" + book.getSchemaVersion());
        }
        for (String id : book.getRecipeIdsList()) {
            if (!validId(id)) {
                throw new IllegalArgumentException("丹方进度里有坏的 ID：" + id);
            }
            if (!known.add(id)) {
                throw new IllegalArgumentException("丹方进度里丹方重复：" + id);
            }
        }
        return Collections.unmodifiableSortedSet(known);
    }

    public static void write(BodyActivity.Builder activity, Collection<String> known) {
        // 整份覆盖写入，按字典序排好，同一组丹方总是同一份字节。
        var book = PillRecipeBook.newBuilder().setSchemaVersion(SCHEMA_VERSION);
        for (String id : new TreeSet<>(known)) {
            if (!validId(id)) {
                throw new IllegalArgumentException("丹方 ID 不合法：" + id);
            }
            book.addRecipeIds(id);
        }
        activity.putProgress(PROGRESS_KEY, Any.pack(book.build()));
    }

    private static boolean validId(String id) {
        return id != null && id.matches("[a-z][a-z0-9_]*");
    }
}
