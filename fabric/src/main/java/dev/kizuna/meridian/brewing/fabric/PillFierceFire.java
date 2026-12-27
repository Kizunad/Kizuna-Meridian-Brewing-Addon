package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.FireKind;
import java.util.Locale;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/** 整座放下的丹炉，此刻哪一种火烧得旺：炼到武火、还没封炉时，丹方用的那一种。只管火苗画多大，规则不读。 */
enum PillFierceFire implements StringRepresentable {
    NONE, SUN, SOUL;

    static final EnumProperty<PillFierceFire> FIERCE = EnumProperty.create("fierce", PillFierceFire.class);

    static PillFierceFire of(FireKind fire) {
        return fire == FireKind.SOUL_FIRE ? SOUL : SUN;
    }

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
