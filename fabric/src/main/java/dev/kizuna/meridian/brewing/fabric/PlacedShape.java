package dev.kizuna.meridian.brewing.fabric;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 整座放下的炉占哪些格、每格什么形状。尺寸表按部位给方盒（像素），这里切到一格一格里。
 *
 * <p>格子坐标以主格为 (0, 0, 0)，正面朝北（-Z）。像素坐标从 {@code origin} 算起：占地是单数格的炉，原点就是主格底面中心；
 * 双数格的炉（2×2）原点在四格相接的角上，离主格底面中心差半格。</p>
 *
 * @param cells 占住的格和它在四个朝向上的形状，主格也在里面；形状可以是空的（锅口里那种占着不挡路的格）
 * @param pool 另外点得到、但不挡路的部分：锅里的汤。没有就是空表
 * @param origin 模型原点离主格底面中心多远（像素）
 */
record PlacedShape(Map<BlockPos, Map<Direction, VoxelShape>> cells, Map<BlockPos, Map<Direction, VoxelShape>> pool,
                   Vec3 origin) {
    private static final int CELL = 16;
    private static final int HALF = CELL / 2;

    /** 随包的尺寸表。 */
    static JsonObject load(String path) {
        try (InputStream input = PlacedShape.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IllegalStateException("缺炉子的尺寸表 " + path);
            }
            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** 读 {@code boxes}（方盒）、{@code origin} 和 {@code pool}（可省）；{@code hollow} 是另外占住、但不挡路的格。 */
    static PlacedShape read(JsonObject json, List<BlockPos> hollow) {
        Vec3 origin = json.has("origin") ? point(json, "origin") : Vec3.ZERO;
        Map<BlockPos, VoxelShape> shapes = new LinkedHashMap<>();
        for (JsonElement element : json.getAsJsonArray("boxes")) {
            JsonObject box = element.getAsJsonObject();
            cut(shapes, point(box, "from").add(origin), point(box, "to").add(origin));
        }
        for (BlockPos cell : hollow) {
            shapes.putIfAbsent(cell, Shapes.empty());
        }
        if (!shapes.containsKey(BlockPos.ZERO)) {
            throw new IllegalStateException("尺寸表里主格没有实体");
        }
        Map<BlockPos, VoxelShape> pool = new LinkedHashMap<>();
        if (json.has("pool")) {
            JsonObject box = json.getAsJsonObject("pool");
            cut(pool, point(box, "from").add(origin), point(box, "to").add(origin));
        }
        if (!shapes.keySet().containsAll(pool.keySet())) {
            throw new IllegalStateException("汤漫到了没占住的格里");
        }
        pool.replaceAll((cell, soup) -> Shapes.or(soup, shapes.get(cell)));
        return new PlacedShape(turned(shapes), turned(pool), origin);
    }

    private static Map<BlockPos, Map<Direction, VoxelShape>> turned(Map<BlockPos, VoxelShape> shapes) {
        // 四个朝向各算一次，之后只查表；留着写进来的顺序，每次开服都一样。
        Map<BlockPos, Map<Direction, VoxelShape>> cells = new LinkedHashMap<>();
        shapes.forEach((cell, shape) -> cells.put(cell, Shapes.rotateHorizontal(shape.optimize())));
        return Collections.unmodifiableMap(cells);
    }

    /** 把一个大方盒切到它碰到的每一格里。 */
    private static void cut(Map<BlockPos, VoxelShape> shapes, Vec3 from, Vec3 to) {
        for (int x = index(from.x + HALF); x * CELL - HALF < to.x; x++) {
            for (int y = index(from.y); y * CELL < to.y; y++) {
                for (int z = index(from.z + HALF); z * CELL - HALF < to.z; z++) {
                    double west = x * CELL - HALF;
                    double north = z * CELL - HALF;
                    double bottom = y * CELL;
                    VoxelShape piece = Block.box(Math.max(from.x, west) - west, Math.max(from.y, bottom) - bottom,
                            Math.max(from.z, north) - north, Math.min(to.x, west + CELL) - west,
                            Math.min(to.y, bottom + CELL) - bottom, Math.min(to.z, north + CELL) - north);
                    shapes.merge(new BlockPos(x, y, z), piece, Shapes::or);
                }
            }
        }
    }

    private static int index(double pixels) {
        return (int) Math.floor(pixels / CELL);
    }

    /** 尺寸表里的一个像素点。 */
    static Vec3 point(JsonObject json, String key) {
        JsonArray array = json.getAsJsonArray(key);
        return new Vec3(array.get(0).getAsDouble(), array.get(1).getAsDouble(), array.get(2).getAsDouble());
    }

    /** 尺寸表里的一列像素点；没写就是空的。 */
    static List<Vec3> points(JsonObject json, String key) {
        List<Vec3> points = new ArrayList<>();
        if (json.has(key)) {
            for (JsonElement element : json.getAsJsonArray(key)) {
                JsonArray row = element.getAsJsonArray();
                points.add(new Vec3(row.get(0).getAsDouble(), row.get(1).getAsDouble(), row.get(2).getAsDouble()));
            }
        }
        return List.copyOf(points);
    }

    /** 从模型原点算的一个像素点落在哪一格。 */
    BlockPos cellOf(Vec3 pixels) {
        Vec3 at = pixels.add(origin);
        return new BlockPos(index(at.x + HALF), index(at.y), index(at.z + HALF));
    }

    /** 从模型原点算的一个像素点在世界里的位置。 */
    Vec3 spot(BlockPos core, Vec3 pixels, Direction facing) {
        return world(core, pixels.add(origin), facing);
    }

    static BlockPos cell(JsonArray array) {
        return new BlockPos(array.get(0).getAsInt(), array.get(1).getAsInt(), array.get(2).getAsInt());
    }

    /** 尺寸表里的一列格子；没写就是空的。 */
    static List<BlockPos> cells(JsonObject json, String key) {
        List<BlockPos> cells = new ArrayList<>();
        if (json.has(key)) {
            json.getAsJsonArray(key).forEach(element -> cells.add(cell(element.getAsJsonArray())));
        }
        return List.copyOf(cells);
    }

    /** 这一格的形状；没占的格是空的。 */
    VoxelShape at(BlockPos cell, Direction facing) {
        Map<Direction, VoxelShape> turned = cells.get(cell);
        return turned == null ? Shapes.empty() : turned.get(facing);
    }

    /** 准星点得到的形状：炉身加上锅里的汤。 */
    VoxelShape outline(BlockPos cell, Direction facing) {
        Map<Direction, VoxelShape> turned = pool.get(cell);
        return turned == null ? at(cell, facing) : turned.get(facing);
    }

    /** 尺寸表里的一格在世界里的位置。 */
    static BlockPos world(BlockPos core, BlockPos cell, Direction facing) {
        return core.offset(cell.rotate(turn(facing)));
    }

    /** 离主格底面中心这么多像素的一点在世界里的位置。 */
    static Vec3 world(BlockPos core, Vec3 pixels, Direction facing) {
        Vec3 blocks = pixels.scale(1.0 / CELL);
        Vec3 turned = switch (turn(facing)) {
            case NONE -> blocks;
            case CLOCKWISE_90 -> new Vec3(-blocks.z, blocks.y, blocks.x);
            case CLOCKWISE_180 -> new Vec3(-blocks.x, blocks.y, -blocks.z);
            case COUNTERCLOCKWISE_90 -> new Vec3(blocks.z, blocks.y, -blocks.x);
        };
        return Vec3.atBottomCenterOf(core).add(turned);
    }

    /** 从正面朝北转到 {@code facing} 要转多少。 */
    static Rotation turn(Direction facing) {
        return switch (facing) {
            case EAST -> Rotation.CLOCKWISE_90;
            case SOUTH -> Rotation.CLOCKWISE_180;
            case WEST -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    /**
     * 镜像以后正面朝哪边。左右对称的炉照原版翻；2×2 这种主格不在正中的，翻过去占的地方对不上，
     * 就换一个占地对得上的朝向，免得用结构方块镜像摆出来缺格。
     */
    Direction mirrored(Mirror mirror, Direction facing) {
        Direction wanted = mirror.mirror(facing);
        if (fits(mirror, facing, wanted)) {
            return wanted;
        }
        for (Direction other : Direction.Plane.HORIZONTAL) {
            if (fits(mirror, facing, other)) {
                return other;
            }
        }
        return wanted;
    }

    private boolean fits(Mirror mirror, Direction facing, Direction turned) {
        return cells.keySet().stream().allMatch(cell -> cells.containsKey(mirrored(cell, mirror, facing, turned)));
    }

    /** 正面朝 {@code facing} 时的 {@code cell}，镜像以后是朝 {@code turned} 的炉的哪一格。 */
    static BlockPos mirrored(BlockPos cell, Mirror mirror, Direction facing, Direction turned) {
        BlockPos there = cell.rotate(turn(facing));
        BlockPos flipped = switch (mirror) {
            case NONE -> there;
            case LEFT_RIGHT -> new BlockPos(there.getX(), there.getY(), -there.getZ());
            case FRONT_BACK -> new BlockPos(-there.getX(), there.getY(), there.getZ());
        };
        return switch (turn(turned)) {
            case NONE -> flipped;
            case CLOCKWISE_90 -> flipped.rotate(Rotation.COUNTERCLOCKWISE_90);
            case CLOCKWISE_180 -> flipped.rotate(Rotation.CLOCKWISE_180);
            case COUNTERCLOCKWISE_90 -> flipped.rotate(Rotation.CLOCKWISE_90);
        };
    }
}
