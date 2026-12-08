package com.seibel.distanthorizons.common.wrappers.chunk;

#if MC_VER <= MC_1_7_10
import com.seibel.distanthorizons.common.wrappers.block.BlockStateWrapper;
import com.seibel.distanthorizons.core.enums.EDhArchitectureCraftShape;
import com.seibel.distanthorizons.core.enums.EDhDirection;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.registry.GameData;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.chunk.Chunk;

/** Snapshots ArchitectureCraft materials and the direction of supported roof tiles. */
final class ArchitectureCraftShapeData
{
	private static final String TILE_CLASS = "gcewing.architecture.common.tile.TileShape";
	// Persistent ArchitectureCraft shape IDs.
	private static final int ROOF_TILE = 0;
	private static final int BEVELLED_OUTER_CORNER = 18;
	private static final int BEVELLED_INNER_CORNER = 19;
	// ArchitectureCraft's local up and local north after applying its mounting side and turn.
	private static final EDhDirection[] ROOF_MOUNT = {
		EDhDirection.UP, EDhDirection.DOWN, EDhDirection.SOUTH, EDhDirection.NORTH, EDhDirection.EAST, EDhDirection.WEST
	};
	private static final EDhDirection[][] LOW_EDGE = {
		{EDhDirection.NORTH, EDhDirection.WEST, EDhDirection.SOUTH, EDhDirection.EAST},
		{EDhDirection.SOUTH, EDhDirection.WEST, EDhDirection.NORTH, EDhDirection.EAST},
		{EDhDirection.UP, EDhDirection.WEST, EDhDirection.DOWN, EDhDirection.EAST},
		{EDhDirection.UP, EDhDirection.EAST, EDhDirection.DOWN, EDhDirection.WEST},
		{EDhDirection.UP, EDhDirection.SOUTH, EDhDirection.DOWN, EDhDirection.NORTH},
		{EDhDirection.UP, EDhDirection.NORTH, EDhDirection.DOWN, EDhDirection.SOUTH}
	};

	private static final class Shape
	{
		final Block sourceBlock;
		final BlockStateWrapper state;

		Shape(Block sourceBlock, BlockStateWrapper state)
		{
			this.sourceBlock = sourceBlock;
			this.state = state;
		}
	}

	private final Int2ObjectOpenHashMap<Shape> shapes = new Int2ObjectOpenHashMap<>();

	static ArchitectureCraftShapeData capture(Chunk chunk, ILevelWrapper level)
	{
		if (chunk.chunkTileEntityMap.isEmpty() || !Loader.isModLoaded("ArchitectureCraft"))
		{
			return null;
		}

		ArchitectureCraftShapeData result = null;
		for (Object value : chunk.chunkTileEntityMap.values())
		{
			if (!(value instanceof TileEntity) || !TILE_CLASS.equals(value.getClass().getName()))
			{
				continue;
			}
			TileEntity tile = (TileEntity) value;
			if (tile.isInvalid())
			{
				continue;
			}

			NBTTagCompound tag = new NBTTagCompound();
			tile.writeToNBT(tag);
			if (!tag.hasKey("Shape") || !tag.hasKey("BaseName"))
			{
				continue;
			}

			Block material = GameData.getBlockRegistry().getObject(tag.getString("BaseName"));
			if (material == null || !material.isOpaqueCube())
			{
				continue;
			}

			int x = tile.xCoord & 15;
			int y = tile.yCoord;
			int z = tile.zCoord & 15;
			Block source = chunk.getBlock(x, y, z);
			BlockStateWrapper base = BlockStateWrapper.fromBlockState(material, tag.getInteger("BaseData"), level);
			int turn = tag.getByte("turn");
			int side = tag.getByte("side");
			EDhArchitectureCraftShape model;
			switch (tag.getInteger("Shape"))
			{
				case ROOF_TILE: model = EDhArchitectureCraftShape.ROOF_TILE; break;
				case BEVELLED_INNER_CORNER: model = EDhArchitectureCraftShape.BEVELLED_INNER; break;
				case BEVELLED_OUTER_CORNER: model = EDhArchitectureCraftShape.BEVELLED_OUTER; break;
				default: model = null; break;
			}
			boolean detailedShape = model != null && side >= 0 && side < ROOF_MOUNT.length
				&& turn >= 0 && turn < 4 && tag.getByte("offsetX") == 0;
			BlockStateWrapper cladding = null;
			if (detailedShape && tag.hasKey("Name2"))
			{
				Block surface = Block.getBlockFromName(tag.getString("Name2"));
				if (surface != null && surface.isOpaqueCube())
				{
					cladding = BlockStateWrapper.fromBlockState(surface, tag.getInteger("Data2"), level);
				}
			}
			EDhDirection lowEdge = detailedShape ? LOW_EDGE[side][turn] : null;
			EDhDirection mount = detailedShape ? ROOF_MOUNT[side] : EDhDirection.UP;
			BlockStateWrapper shape = detailedShape
				? BlockStateWrapper.fromArchitectureCraftMaterial(base, cladding, lowEdge, mount, model, level)
				: BlockStateWrapper.fromArchitectureCraftMaterial(base, null, null, level);
			if (result == null)
			{
				result = new ArchitectureCraftShapeData();
			}
			result.shapes.put(positionKey(x, y, z), new Shape(source, shape));
		}
		return result;
	}

	BlockStateWrapper get(Chunk chunk, int x, int y, int z)
	{
		Shape shape = this.shapes.get(positionKey(x, y, z));
		return shape != null && shape.sourceBlock == chunk.getBlock(x, y, z) ? shape.state : null;
	}

	int getStateHash()
	{
		int hash = 0;
		for (Int2ObjectMap.Entry<Shape> entry : this.shapes.int2ObjectEntrySet())
		{
			hash += Integer.rotateLeft(entry.getValue().state.hashCode(), entry.getIntKey() & 31)
				^ (entry.getIntKey() * 227);
		}
		return hash;
	}

	private static int positionKey(int x, int y, int z) { return (y << 8) | (x << 4) | z; }
}
#endif
