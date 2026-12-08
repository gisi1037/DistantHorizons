package com.seibel.distanthorizons.common.wrappers.chunk;

#if MC_VER <= MC_1_7_10
import com.seibel.distanthorizons.common.backports.FakeBlockState;
import com.seibel.distanthorizons.common.wrappers.block.BlockStateWrapper;
import com.seibel.distanthorizons.core.logging.DhLogger;
import com.seibel.distanthorizons.core.logging.DhLoggerBuilder;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos;
import com.seibel.distanthorizons.core.util.LodUtil;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.chunk.Chunk;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Captures a representative material and the independent light emission of multipart cells. */
final class ForgeMultipartData
{
	private static final DhLogger LOGGER = new DhLoggerBuilder().build();
	private static final String TILE_CLASS = "codechicken.multipart.TileMultipart";
	private static final ClassValue<Boolean> MULTIPART_TILE = new ClassValue<Boolean>()
	{
		@Override
		protected Boolean computeValue(Class<?> type)
		{
			for (Class<?> parent = type; parent != null; parent = parent.getSuperclass())
			{
				if (TILE_CLASS.equals(parent.getName())) { return true; }
			}
			return false;
		}
	};

	private static final class Methods
	{
		static final Methods INSTANCE = load();
		final Class<?> microblock;
		final Class<?> blockMaterial;
		final Method parts;
		final Method tileLight;
		final Method material;
		final Method bounds;
		final Method block;
		final Method metadata;
		final Field min;
		final Field max;
		final Field x;
		final Field y;
		final Field z;

		private Methods() throws ReflectiveOperationException
		{
			Class<?> tile = Class.forName(TILE_CLASS);
			this.microblock = Class.forName("codechicken.microblock.Microblock");
			this.blockMaterial = Class.forName("codechicken.microblock.BlockMicroMaterial");
			this.parts = tile.getMethod("jPartList");
			this.tileLight = tile.getMethod("getLightValue");
			this.material = this.microblock.getMethod("getIMaterial");
			this.bounds = this.microblock.getMethod("getBounds");
			this.block = this.blockMaterial.getMethod("block");
			this.metadata = this.blockMaterial.getMethod("meta");
			Class<?> cuboid = this.bounds.getReturnType();
			this.min = cuboid.getField("min");
			this.max = cuboid.getField("max");
			Class<?> vector = this.min.getType();
			this.x = vector.getField("x");
			this.y = vector.getField("y");
			this.z = vector.getField("z");
		}

		private static Methods load()
		{
			try
			{
				return new Methods();
			}
			catch (ReflectiveOperationException | LinkageError e)
			{
				LOGGER.warn("Couldn't initialize ForgeMultipart LOD capture.", e);
				return null;
			}
		}
	}

	static final class Cell
	{
		final BlockStateWrapper material;
		final int light;
		final Block container;

		Cell(BlockStateWrapper material, int light, Block container)
		{
			this.material = material;
			this.light = light;
			this.container = container;
		}
	}

	private final Int2ObjectOpenHashMap<Cell> cells = new Int2ObjectOpenHashMap<>();

	static ForgeMultipartData capture(Chunk chunk, ILevelWrapper level)
	{
		ForgeMultipartData result = null;
		for (Object entry : chunk.chunkTileEntityMap.values())
		{
			if (!(entry instanceof TileEntity) || !MULTIPART_TILE.get(entry.getClass())) { continue; }
			TileEntity tile = (TileEntity) entry;
			if (tile.isInvalid()) { continue; }
			Methods api = Methods.INSTANCE;
			if (api == null) { return null; }

			try
			{
				int x = tile.xCoord & 15;
				int z = tile.zCoord & 15;
				Cell cell = captureCell(api, tile, chunk.getBlock(x, tile.yCoord, z), level);
				if (cell.material != null || cell.light > 0)
				{
					if (result == null) { result = new ForgeMultipartData(); }
					result.cells.put(key(x, tile.yCoord, z), cell);
				}
			}
			catch (ReflectiveOperationException e)
			{
				LOGGER.debug("Could not sample a ForgeMultipart tile for distant rendering.", e);
			}
		}
		return result;
	}

	private static Cell captureCell(Methods api, TileEntity tile, Block container, ILevelWrapper level)
		throws ReflectiveOperationException
	{
		int light = (Integer) api.tileLight.invoke(tile);
		double largestVolume = -1;
		Block dominantBlock = null;
		int dominantMetadata = 0;
		for (Object part : (List<?>) api.parts.invoke(tile))
		{
			if (!api.microblock.isInstance(part)) { continue; }
			Object source = api.material.invoke(part);
			if (!api.blockMaterial.isInstance(source)) { continue; }

			Block block = (Block) api.block.invoke(source);
			int metadata = (Integer) api.metadata.invoke(source);
			light = Math.max(light, FakeBlockState.getLightEmission(block, metadata));
			Object bounds = api.bounds.invoke(part);
			Object min = api.min.get(bounds);
			Object max = api.max.get(bounds);
			double volume = (api.x.getDouble(max) - api.x.getDouble(min))
				* (api.y.getDouble(max) - api.y.getDouble(min))
				* (api.z.getDouble(max) - api.z.getDouble(min));
			if (volume > largestVolume)
			{
				largestVolume = volume;
				dominantBlock = block;
				dominantMetadata = metadata;
			}
		}
		BlockStateWrapper material = dominantBlock == null ? null
			: BlockStateWrapper.fromMultipartMaterial(BlockStateWrapper.fromBlockState(dominantBlock, dominantMetadata, level), level);
		return new Cell(material, Math.max(0, Math.min(LodUtil.MAX_MC_LIGHT, light)), container);
	}

	Cell get(Chunk chunk, int x, int y, int z)
	{
		Cell cell = this.cells.get(key(x, y, z));
		return cell != null && cell.container == chunk.getBlock(x, y, z) ? cell : null;
	}

	void appendLightSources(List<DhBlockPos> result, int chunkX, int chunkZ)
	{
		for (Int2ObjectMap.Entry<Cell> entry : this.cells.int2ObjectEntrySet())
		{
			int key = entry.getIntKey();
			if (entry.getValue().light > 0)
			{
				result.add(new DhBlockPos(chunkX + ((key >>> 4) & 15), key >> 8, chunkZ + (key & 15)));
			}
		}
	}

	int getStateHash()
	{
		int hash = 0;
		for (Int2ObjectMap.Entry<Cell> entry : this.cells.int2ObjectEntrySet())
		{
			Cell cell = entry.getValue();
			int materialHash = cell.material == null ? 0 : cell.material.hashCode();
			hash += Integer.rotateLeft(materialHash * 31 + cell.light, entry.getIntKey() & 31) ^ (entry.getIntKey() * 227);
		}
		return hash;
	}

	private static int key(int x, int y, int z) { return (y << 8) | (x << 4) | z; }
}
#endif
