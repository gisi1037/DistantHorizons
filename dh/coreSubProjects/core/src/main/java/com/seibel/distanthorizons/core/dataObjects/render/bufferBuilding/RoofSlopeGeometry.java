package com.seibel.distanthorizons.core.dataObjects.render.bufferBuilding;

import com.seibel.distanthorizons.api.enums.rendering.EDhApiBlockMaterial;
import com.seibel.distanthorizons.core.dataObjects.render.columnViews.ColumnRenderView;
import com.seibel.distanthorizons.core.dataObjects.render.ColumnRenderSource.RoofSurface;
import com.seibel.distanthorizons.core.enums.EDhArchitectureCraftShape;
import com.seibel.distanthorizons.core.enums.EDhDirection;
import com.seibel.distanthorizons.core.util.RenderDataPointUtil;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.IClientLevelWrapper;
import com.seibel.distanthorizons.coreapi.util.ColorUtil;

/** A one-block rise over the width of a DH surface sample. */
final class RoofSlopeGeometry
{
	static void addTop(LodQuadBuilder builder, IClientLevelWrapper level, EDhDirection lowEdge,
		short minX, short baseY, short minZ, short width, int color, short texture,
		byte material, byte skyLight, byte blockLight)
	{
		int[][] corners = LodQuadBuilder.DIRECTION_VERTEX_IBO_QUAD[EDhDirection.UP.faceIndex];
		byte heights = 0;
		for (int i = 0; i < corners.length; i++)
		{
			if (isHighCorner(lowEdge, corners[i][0], corners[i][1]))
			{
				heights |= 1 << i;
			}
		}

		// Blend the axial light contributions using the squared components of the actual face normal.
		// A coarse sample has a one-block rise across its full width.
		// Unit slopes can also supply their second normal axis to Angelica.
		float horizontalWeight = 1.0F / (width * width + 1.0F);
		float up = level.getShade(EDhDirection.UP);
		float shade = up + (level.getShade(lowEdge) - up) * horizontalWeight;
		builder.addRoofQuad(EDhDirection.UP, minX, baseY, minZ, width, heights,
			ColorUtil.applyShade(color, shade), texture, material, skyLight, blockLight, textureQuarterTurns(lowEdge), lowEdge);
	}

	// Corners use X/Y/Z bits 0/1/2 and outward winding. Triangles repeat their last vertex.
	private static final int[][] MOUNTED_FACES = {
		{7, 1, 0, 6}, {0, 1, 5, 4}, {4, 5, 7, 6}, {0, 4, 6, 6}, {1, 7, 5, 5}
	};

	static void addMountedTile(LodQuadBuilder builder, IClientLevelWrapper level, RoofSurface roof,
		short x, short y, short z, int baseColor, int surfaceColor, byte baseMaterial, byte skyLight, byte blockLight)
	{
		EDhDirection positiveZ = roof.lowEdge.opposite();
		EDhDirection positiveY = roof.mount;
		EDhDirection positiveX = cross(positiveY, positiveZ);
		EDhDirection[] faceDirections = {positiveY, positiveY.opposite(), positiveZ, positiveX.opposite(), positiveX};
		for (int i = 0; i < MOUNTED_FACES.length; i++)
		{
			EDhDirection direction = faceDirections[i];
			short corners = 0;
			for (int j = 0; j < 4; j++)
			{
				corners |= transformCorner(MOUNTED_FACES[i][j], positiveX, positiveY, positiveZ) << (j * 3);
			}
			boolean slope = i == 0;
			float shade = level.getShade(direction);
			if (slope) { shade = (shade + level.getShade(roof.lowEdge)) * 0.5F; }
			builder.addMountedRoofQuad(direction, x, y, z, corners,
				ColorUtil.applyShade(slope ? surfaceColor : baseColor, shade), slope ? roof.topTexture : roof.baseTexture,
				slope ? roof.topMaterial : baseMaterial, skyLight, slope ? (byte) Math.max(blockLight, roof.emission) : blockLight,
				slope ? roof.lowEdge : null);
		}
	}

	static int transformCorner(int corner, EDhDirection x, EDhDirection y, EDhDirection z)
	{
		int dx = ((corner & 1) == 0 ? -1 : 1);
		int dy = ((corner & 2) == 0 ? -1 : 1);
		int dz = ((corner & 4) == 0 ? -1 : 1);
		int wx = dx * x.normal.x + dy * y.normal.x + dz * z.normal.x;
		int wy = dx * x.normal.y + dy * y.normal.y + dz * z.normal.y;
		int wz = dx * x.normal.z + dy * y.normal.z + dz * z.normal.z;
		return (wx > 0 ? 1 : 0) | (wy > 0 ? 2 : 0) | (wz > 0 ? 4 : 0);
	}

	static EDhDirection cross(EDhDirection a, EDhDirection b)
	{
		int x = a.normal.y * b.normal.z - a.normal.z * b.normal.y;
		int y = a.normal.z * b.normal.x - a.normal.x * b.normal.z;
		int z = a.normal.x * b.normal.y - a.normal.y * b.normal.x;
		for (EDhDirection dir : EDhDirection.ALL)
		{
			if (dir.normal.x == x && dir.normal.y == y && dir.normal.z == z) { return dir; }
		}
		throw new IllegalArgumentException("Expected perpendicular roof axes");
	}

	static void addBoundary(LodQuadBuilder builder, IClientLevelWrapper level,
		EDhDirection lowEdge, EDhDirection face, short x, short baseY, short z, short width,
		int color, short texture, byte material, byte skyLight, byte blockLight,
		ColumnRenderView adjacent)
	{
		int adjIndex = findOpaqueSpan(adjacent, baseY);
		long neighbor = adjIndex >= 0 ? adjacent.get(adjIndex) : RenderDataPointUtil.EMPTY_DATA;
		int upper = edgeHeights(lowEdge, face);
		int lower = 0;
		if (neighbor != RenderDataPointUtil.EMPTY_DATA)
		{
			int neighborHeights = 3;
			RoofSurface adjacentShape = adjacent.renderArchitectureCraftShapes ? adjacent.getArchitectureCraftShape(adjIndex) : null;
			if (adjacentShape != null && adjacentShape.shape == EDhArchitectureCraftShape.ROOF_TILE
				&& adjacentShape.mount == EDhDirection.UP && RenderDataPointUtil.getYMax(neighbor) == baseY + 1)
			{
				neighborHeights = edgeHeights(adjacentShape.lowEdge, face.opposite());
			}
			else
			{
				// The ordinary column's side was culled against this roof's full LOD cell.
				// Close the portion exposed by the diagonal, facing out from the neighbor.
				EDhDirection opposite = face.opposite();
				addSide(builder, opposite, x, baseY, z, width, upper, 3,
					ColorUtil.applyShade(RenderDataPointUtil.getColor(neighbor), level.getShade(opposite)),
					(short) 0, RenderDataPointUtil.getBlockMaterialId(neighbor),
					skyLight, RenderDataPointUtil.getLightBlock(neighbor));
			}

			// An edge crossing at half a block cannot be represented in this vertex format.
			// Keep both outward-facing wedge sides when the edges cross.
			boolean edgesCross = (upper & ~neighborHeights) != 0 && (neighborHeights & ~upper) != 0;
			lower = edgesCross ? 0 : neighborHeights;
		}

		addSide(builder, face, x, baseY, z, width, lower, upper,
			ColorUtil.applyShade(color, level.getShade(face)), texture, material, skyLight, blockLight);
	}

	static int findOpaqueSpan(ColumnRenderView column, int y)
	{
		if (column != null)
		{
			for (int i = 0; i < column.size; i++)
			{
				long point = column.get(i);
				if (!RenderDataPointUtil.doesDataPointExist(point) || RenderDataPointUtil.getYMax(point) <= y)
				{
					break;
				}
				if (RenderDataPointUtil.getYMin(point) <= y)
				{
					if (RenderDataPointUtil.getAlpha(point) == 255
						&& RenderDataPointUtil.getBlockMaterialId(point) != EDhApiBlockMaterial.AIR.index)
					{
						return i;
					}
					break;
				}
			}
		}
		return -1;
	}

	private static void addSide(LodQuadBuilder builder, EDhDirection face, short x, short y, short z,
		short width, int lower, int upper, int color, short texture, byte material, byte skyLight, byte blockLight)
	{
		if ((upper & ~lower) == 0)
		{
			return;
		}
		int[][] corners = LodQuadBuilder.DIRECTION_VERTEX_IBO_QUAD[face.faceIndex];
		byte heights = 0;
		for (int i = 0; i < corners.length; i++)
		{
			int edge = corners[i][1] == 0 ? lower : upper;
			heights |= ((edge >>> corners[i][0]) & 1) << i;
		}
		builder.addRoofQuad(face, x, y, z, width, heights, color, texture, material, skyLight, blockLight, 0, null);
	}

	/** Local roof UVs follow the downhill direction and start at the high edge. */
	private static int textureQuarterTurns(EDhDirection lowEdge)
	{
		switch (lowEdge)
		{
			case NORTH: return 2;
			case WEST: return 3;
			case SOUTH: return 0;
			case EAST: return 1;
			default: throw new IllegalArgumentException("Expected a horizontal roof slope: " + lowEdge);
		}
	}

	/** Two height bits ordered by increasing world X or Z along the face. */
	private static int edgeHeights(EDhDirection lowEdge, EDhDirection face)
	{
		switch (face)
		{
			case NORTH: return (isHighCorner(lowEdge, 0, 0) ? 1 : 0) | (isHighCorner(lowEdge, 1, 0) ? 2 : 0);
			case SOUTH: return (isHighCorner(lowEdge, 0, 1) ? 1 : 0) | (isHighCorner(lowEdge, 1, 1) ? 2 : 0);
			case WEST: return (isHighCorner(lowEdge, 0, 0) ? 1 : 0) | (isHighCorner(lowEdge, 0, 1) ? 2 : 0);
			case EAST: return (isHighCorner(lowEdge, 1, 0) ? 1 : 0) | (isHighCorner(lowEdge, 1, 1) ? 2 : 0);
			default: throw new IllegalArgumentException("Expected a horizontal roof edge: " + face);
		}
	}

	private static boolean isHighCorner(EDhDirection lowEdge, int x, int z)
	{
		switch (lowEdge)
		{
			case NORTH: return z == 1;
			case SOUTH: return z == 0;
			case WEST: return x == 1;
			case EAST: return x == 0;
			default: throw new IllegalArgumentException("Expected a horizontal roof slope: " + lowEdge);
		}
	}
}
