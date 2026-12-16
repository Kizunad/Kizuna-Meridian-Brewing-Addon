package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.IngredientBatch;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import java.util.ArrayList;
import java.util.Optional;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** 读写丹炉里正在炼的那一炉；料的格式和釜的一样。 */
final class PillFurnaceSnapshots {
    private PillFurnaceSnapshots() {
    }

    static void write(ValueOutput output, PillFurnace.Snapshot snapshot) {
        output.putString("recipe", snapshot.recipeId());
        output.putString("state", snapshot.state().name());
        ValueOutput.ValueOutputList primaries = output.childrenList("primaries");
        for (IngredientBatch batch : snapshot.primaries()) {
            BrewCauldronSnapshots.writeBatch(primaries.addChild(), batch);
        }
        writeTimed(output, "accessory", snapshot.accessory(), snapshot.accessorySeconds());
        writeTimed(output, "catalyst", snapshot.catalyst(), snapshot.catalystSeconds());
        output.putDouble("temperature", snapshot.temperature());
        output.putDouble("stage_seconds", snapshot.stageSeconds());
        output.putDouble("fire_in_band_seconds", snapshot.fireInBandSeconds());
        output.putDouble("tempering_in_band_seconds", snapshot.temperingInBandSeconds());
        output.putDouble("qi_paid_seconds", snapshot.qiPaidSeconds());
        output.putDouble("overheat_seconds", snapshot.overheatSeconds());
        output.putInt("scorch_count", snapshot.scorchCount());
    }

    static PillFurnace.Snapshot read(ValueInput input) {
        var primaries = new ArrayList<IngredientBatch>();
        for (ValueInput child : input.childrenListOrEmpty("primaries")) {
            primaries.add(BrewCauldronSnapshots.readBatch(child));
        }
        Optional<ValueInput> accessory = input.child("accessory");
        Optional<ValueInput> catalyst = input.child("catalyst");
        return new PillFurnace.Snapshot(input.getStringOr("recipe", ""),
                BrewCauldronSnapshots.enumValue(input.getStringOr("state", ""), PillFurnace.State.OPEN),
                primaries,
                accessory.map(BrewCauldronSnapshots::readBatch).orElse(null),
                accessory.map(child -> child.getDoubleOr("seconds", 0.0)).orElse(null),
                catalyst.map(BrewCauldronSnapshots::readBatch).orElse(null),
                catalyst.map(child -> child.getDoubleOr("seconds", 0.0)).orElse(null),
                input.getDoubleOr("temperature", 0.0), input.getDoubleOr("stage_seconds", 0.0),
                input.getDoubleOr("fire_in_band_seconds", 0.0), input.getDoubleOr("tempering_in_band_seconds", 0.0),
                input.getDoubleOr("qi_paid_seconds", 0.0), input.getDoubleOr("overheat_seconds", 0.0),
                input.getIntOr("scorch_count", 0));
    }

    private static void writeTimed(ValueOutput output, String key, IngredientBatch batch, Double seconds) {
        if (batch == null) {
            return;
        }
        ValueOutput child = output.child(key);
        BrewCauldronSnapshots.writeBatch(child, batch);
        child.putDouble("seconds", seconds == null ? 0.0 : seconds);
    }
}
