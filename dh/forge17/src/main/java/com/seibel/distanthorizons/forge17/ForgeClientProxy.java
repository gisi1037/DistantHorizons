/*
 * This file is part of the Distant Horizons mod
 * licensed under the GNU LGPL v3 License.
 * Copyright (C) 2020 James Seibel
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, version 3.
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.seibel.distanthorizons.forge17;

import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.seibel.distanthorizons.common.AbstractModInitializer;
import com.seibel.distanthorizons.common.util.ProxyUtil;
import com.seibel.distanthorizons.common.wrappers.chunk.ChunkWrapper;
import com.seibel.distanthorizons.core.api.internal.ClientApi;
import com.seibel.distanthorizons.core.api.internal.ServerApi;
import com.seibel.distanthorizons.core.api.internal.SharedApi;
import com.seibel.distanthorizons.core.dependencyInjection.SingletonInjector;
import com.seibel.distanthorizons.core.logging.DhLogger;
import com.seibel.distanthorizons.core.logging.DhLoggerBuilder;
import com.seibel.distanthorizons.core.logging.f3.F3Screen;
import com.seibel.distanthorizons.core.wrapperInterfaces.minecraft.IMinecraftClientWrapper;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * This handles all events sent to the client.
 */
public class ForgeClientProxy implements AbstractModInitializer.IEventProxy 
{

    private static final IMinecraftClientWrapper MC = SingletonInjector.INSTANCE.get(IMinecraftClientWrapper.class);
    private static final DhLogger LOGGER = new DhLoggerBuilder().build();
    private static final Map<ChunkCoordIntPair, PendingChunk> PENDING_CHUNKS = new ConcurrentHashMap<>();
    private static volatile long clientTick;

    private static final class PendingChunk
    {
        final World world;
        final long readyTick;

        PendingChunk(World world)
        {
            this.world = world;
            this.readyTick = clientTick + 2;
        }
    }
	
	
	//=======//
	// setup //
	//=======//
	//region
	
    @Override
    public void registerEvents()
    {
        MinecraftForge.EVENT_BUS.register(this);
        FMLCommonHandler.instance()
            .bus()
            .register(this);
		
        ForgePluginPacketSender.setPacketHandler((player, message) -> 
        {
            ClientApi.INSTANCE.pluginMessageReceived(message);
            ServerApi.INSTANCE.pluginMessageReceived(player, message);
        });
    }
	
	//endregion
	
	
	
    //==============//
    // chunk events //
    //==============//
	//region
	
    @SubscribeEvent
    public void clickBlockEvent(PlayerInteractEvent event) 
    {
        if (MC.clientConnectedToDedicatedServer()) 
		{
            ILevelWrapper wrappedLevel = ProxyUtil.getLevelWrapper(event.world);
            if (SharedApi.isChunkAtBlockPosAlreadyUpdating(wrappedLevel, event.x, event.z)) 
			{
                return;
            }
			
            Minecraft.getMinecraft()
	            // add to render thread executor
                .addScheduledTask(() -> 
                {
	                World level = event.world;
                    Chunk chunk = level.getChunkFromBlockCoords(event.x, event.z);
                    ChunkWrapper chunkWrapper = new ChunkWrapper(chunk, wrappedLevel);
                    SharedApi.INSTANCE.applyChunkUpdate(chunkWrapper, wrappedLevel, true);
                });
        }
    }
	
	public static void onClientChunkFilled(Chunk chunk)
	{
		if (!MC.clientConnectedToDedicatedServer())
		{
			return;
		}
		
		World level = chunk.worldObj;
		if (level == null || !level.isRemote)
		{
			return;
		}
		
		PENDING_CHUNKS.put(new ChunkCoordIntPair(chunk.xPosition, chunk.zPosition), new PendingChunk(level));
	}

	/** Dedicated servers send shape data in tile packets after the initial chunk payload. */
	public static void onArchitectureCraftTileUpdated(S35PacketUpdateTileEntity packet)
	{
		NBTTagCompound tag = packet.getNbtCompound();
		World world = Minecraft.getMinecraft().theWorld;
		if (world != null && MC.clientConnectedToDedicatedServer() && tag != null
			&& tag.hasKey("Shape") && tag.hasKey("BaseName"))
		{
			PENDING_CHUNKS.put(new ChunkCoordIntPair(packet.getX() >> 4, packet.getZ() >> 4), new PendingChunk(world));
		}
	}

	public static void onMultipartUpdated(TileEntity tile)
	{
		World world = tile.getWorld();
		if (world != null && world.isRemote && MC.clientConnectedToDedicatedServer())
		{
			PENDING_CHUNKS.put(new ChunkCoordIntPair(tile.xCoord >> 4, tile.zCoord >> 4), new PendingChunk(world));
		}
	}

	@SubscribeEvent
	public void flushClientChunkUpdates(TickEvent.ClientTickEvent event)
	{
		if (event.phase != TickEvent.Phase.END)
		{
			return;
		}
		clientTick++;
		World currentWorld = Minecraft.getMinecraft().theWorld;
		ILevelWrapper level = currentWorld == null || PENDING_CHUNKS.isEmpty() ? null : ProxyUtil.getLevelWrapper(currentWorld);
		for (Map.Entry<ChunkCoordIntPair, PendingChunk> entry : PENDING_CHUNKS.entrySet())
		{
			ChunkCoordIntPair pos = entry.getKey();
			PendingChunk pending = entry.getValue();
			if (level == null || pending.world != currentWorld
				|| !currentWorld.getChunkProvider().chunkExists(pos.chunkXPos, pos.chunkZPos))
			{
				PENDING_CHUNKS.remove(pos, pending);
				continue;
			}
			if (clientTick < pending.readyTick || SharedApi.isChunkAtChunkPosAlreadyUpdating(level, pos.chunkXPos, pos.chunkZPos))
			{
				// DH ignores duplicate queued chunks. Keep the latest update until it can be accepted.
				continue;
			}
			Chunk chunk = currentWorld.getChunkFromChunkCoords(pos.chunkXPos, pos.chunkZPos);
			if (ChunkWrapper.canSaveChunk(chunk) && PENDING_CHUNKS.remove(pos, pending))
			{
				SharedApi.INSTANCE.applyChunkUpdate(new ChunkWrapper(chunk, level), level, true);
			}
		}
	}
	
	//endregion
	
	
	
    //==============//
    // key bindings //
    //==============//
	//region

	@SubscribeEvent
	public void registerKeyBindings(InputEvent.KeyInputEvent event)
	{
		// TODO: Verify and implement for 1.12.2 and older
		/*
		if (Minecraft.getMinecraft().thePlayer == null)
		{
			return;
		}
		// only key presses, not releases
		if (!Keyboard.getEventKeyState())
		{
			return;
		}
		
		DebugKeybindHandler.onKeyPressed(Keyboard.getEventKey());
		*/
	}
	
	//endregion
	
	
	
    //===========//
    // rendering //
    //===========//
	//region

    @SubscribeEvent
    public void afterLevelRenderEvent(TickEvent.RenderTickEvent event)
    {
	    if (event.type.equals(TickEvent.RenderTickEvent.Type.RENDER))
	    {
		    boolean framebufferMixinWasEnabled = MixinFlags.framebufferMixinEnabled;
		    MixinFlags.framebufferMixinEnabled = true;
            try 
            {
                if (!framebufferMixinWasEnabled) 
				{
                    // The splash screen may have created MC's main framebuffer before our redirect was enabled.
                    // Rebuild it once after the first real render tick so the depth attachment becomes a texture.
                    Framebuffer framebuffer = Minecraft.getMinecraft()
                        .getFramebuffer();
                    if (framebuffer != null) 
					{
                        framebuffer.createBindFramebuffer(framebuffer.framebufferWidth, framebuffer.framebufferHeight);
                    }
                }
            } 
			catch (Throwable e) 
			{
                LOGGER.error("Unexpected error in afterLevelRenderEvent: [" + e.getMessage() + "].", e);
            }
        }
    }

    @SubscribeEvent
    public void onRenderOverlay(RenderGameOverlayEvent.Text event) 
    {
        Minecraft mc = Minecraft.getMinecraft();
        if (event.isCanceled()
	        || !mc.gameSettings.showDebugInfo)
        {
			return;
        }

        F3Screen.addStringToDisplay(event.right);
    }
	
	//endregion
	
	
	
}
