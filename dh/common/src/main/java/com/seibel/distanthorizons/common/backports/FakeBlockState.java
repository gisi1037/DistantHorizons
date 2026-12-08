package com.seibel.distanthorizons.common.backports;

#if MC_VER <= MC_1_7_10

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import com.seibel.distanthorizons.common.wrappers.modAccessor.IRpleCommonAccessor;
import com.seibel.distanthorizons.core.dependencyInjection.ModAccessorInjector;
import com.seibel.distanthorizons.core.util.LodUtil;
import com.seibel.distanthorizons.core.wrapperInterfaces.block.IBlockStateWrapper;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;

/**
 * Allows for smoother use of blocks in
 * {@link IBlockStateWrapper}
 */
public class FakeBlockState implements IBlockState
{
	private static final IRpleCommonAccessor RPLE_ACCESSOR = ModAccessorInjector.INSTANCE.get(IRpleCommonAccessor.class);
	private static final String CAELESTIS_CLASS = "com.rwtema.extrautils.block.BlockGreenScreen";
	private static final ConcurrentHashMap<Block, int[]> CAELESTIS_LIGHT_BY_METADATA = new ConcurrentHashMap<>();
	
	public final Block block;
	public final int meta;
	/** also used as the hash code */
	private final int idAndMeta;
	
	
	
	//==============//
	// constructors //
	//==============//
	//region
	
	public FakeBlockState(Block block, int meta) { this(block, meta, Block.getIdFromBlock(block)); }
	public FakeBlockState(Block block, int meta, int blockId)
	{
		this.block = block;
		this.meta = meta;
		this.idAndMeta = packIdAndMeta(blockId, meta);
	}
	
	//endregion
	
	
	
	//=========//
	// getters //
	//=========//
	//region
	
	@Override
	public Material getMaterial() { return this.block.getMaterial(); }
	
	@Override
	public Block getBlock() { return this.block; }
	
	@Override
	public int getMeta() { return this.meta; }
	
	@Override
	public int getLightValue() { return getLightEmission(this.block, this.meta); }
	public static int getLightEmission(Block block, int meta)
	{
		if (isFullBright(block))
		{
			return CAELESTIS_LIGHT_BY_METADATA.computeIfAbsent(block, FakeBlockState::sampleCaelestisEmission)[meta & 15];
		}
		if (RPLE_ACCESSOR != null)
		{
			return RPLE_ACCESSOR.getColor(block, meta);
		}
		
		return Math.min(block.getLightValue(), LodUtil.MAX_MC_LIGHT);
	}
	
	public static boolean isFullBright(Block block)
	{
		return CAELESTIS_CLASS.equals(block.getClass().getName());
	}

	private static int[] sampleCaelestisEmission(Block block)
	{
		// This block's world-aware getter only needs the metadata. Query the mod instead of duplicating its palette.
		FakeWorld world = new FakeWorld();
		int[] levels = new int[16];
		for (int meta = 0; meta < levels.length; meta++)
		{
			world.update(null, null, 0, 0, 0, new FakeBlockState(block, meta));
			levels[meta] = block.getLightValue(world, 0, 0, 0);
		}
		return levels;
	}

	public int getIdAndMeta() { return this.idAndMeta; }
	
	//endregion
	
	
	
	//================//
	// base overrides //
	//================//
	//region
	
	@Override
	public boolean equals(Object obj)
	{
		if (!(obj instanceof FakeBlockState))
		{
			return false;
		}
		
		FakeBlockState that = (FakeBlockState) obj;
		return this.meta == that.meta 
			&& Objects.equals(this.block, that.block);
	}
	
	@Override
	public int hashCode() { return this.idAndMeta; }
	public static int packIdAndMeta(int blockId, int meta) { return (blockId << 16) + meta; }
	
	//endregion
	
	
	
}

#endif
