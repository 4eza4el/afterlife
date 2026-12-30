package mod.afterlife;

import java.util.function.Function;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;

/** Серые блоки потустороннего мира. Руду добавлять сюда же. */
public final class Gray {
    public static Block DIRT, STONE, BEDROCK, WATER;

    public static void register() {
        DIRT = add("gray_dirt", Block::new, BlockBehaviour.Properties.ofFullCopy(Blocks.DIRT));
        STONE = add("gray_stone", Block::new, BlockBehaviour.Properties.ofFullCopy(Blocks.STONE));
        BEDROCK = add("gray_bedrock", Block::new, BlockBehaviour.Properties.ofFullCopy(Blocks.BEDROCK));
        // Ведёт себя как паутина: в ней вязнут и медленно тонут
        WATER = add("gray_water", WebBlock::new,
                BlockBehaviour.Properties.ofFullCopy(Blocks.COBWEB).strength(-1.0F, 3600000.0F));
    }

    private static Block add(String name, Function<BlockBehaviour.Properties, Block> factory,
                             BlockBehaviour.Properties properties) {
        Identifier id = Identifier.fromNamespaceAndPath("afterlife", name);
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
        Block block = Registry.register(BuiltInRegistries.BLOCK, blockKey, factory.apply(properties.setId(blockKey)));
        Registry.register(BuiltInRegistries.ITEM, itemKey,
                new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        return block;
    }
}
