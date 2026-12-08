package com.seibel.distanthorizons.core.dataObjects.render.bufferBuilding;

import com.seibel.distanthorizons.api.enums.rendering.EDhApiBlockMaterial;
import com.seibel.distanthorizons.core.dataObjects.render.ColumnRenderSource.RoofSurface;
import com.seibel.distanthorizons.core.dataObjects.render.columnViews.ColumnRenderView;
import com.seibel.distanthorizons.core.enums.EDhArchitectureCraftShape;
import com.seibel.distanthorizons.core.enums.EDhDirection;
import com.seibel.distanthorizons.core.util.RenderDataPointUtil;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.IClientLevelWrapper;
import com.seibel.distanthorizons.coreapi.util.ColorUtil;

/** Both bevels are clipped unit cubes. Corner bits encode local X, Y and Z. */
final class BevelledCornerGeometry
{
	private BevelledCornerGeometry() { }

	static void addSpan(LodQuadBuilder builder, IClientLevelWrapper level, RoofSurface shape,
		short x, short minY, short maxY, short z, int baseColor, int surfaceColor, byte baseMaterial,
		byte skyLight, byte blockLight, ColumnRenderView[] adjacent, long above, RoofSurface shapeAbove,
		long below, RoofSurface shapeBelow, boolean wholeSpan)
	{
		EDhDirection up = shape.mount;
		EDhDirection north = shape.lowEdge;
		EDhDirection east = RoofSlopeGeometry.cross(up, north.opposite());
		boolean inner = shape.shape == EDhArchitectureCraftShape.BEVELLED_INNER;

		// The outer corner keeps the tetrahedron at the lower south-west corner.
		// The inner corner removes its opposite tetrahedron at the upper north-east corner.
		int solidCorners = 0;
		for (int corner = 0; corner < 8; corner++)
		{
			if (inner ? corner != 3 : Integer.bitCount(corner ^ 4) <= 1)
			{
				solidCorners |= 1 << RoofSlopeGeometry.transformCorner(corner, east, up, north.opposite());
			}
		}

		int[] cutEdge = inner ? new int[]{2, 7, 1} : new int[]{0, 6, 5};
		short cut = packTriangle(
			RoofSlopeGeometry.transformCorner(cutEdge[0], east, up, north.opposite()),
			RoofSlopeGeometry.transformCorner(cutEdge[1], east, up, north.opposite()),
			RoofSlopeGeometry.transformCorner(cutEdge[2], east, up, north.opposite()));
		float cutShade = (level.getShade(up) + level.getShade(north) + level.getShade(east)) / 3;
		byte cutNormal = packNormal(up, north, east);
		byte cutLight = (byte) Math.max(blockLight, shape.emission);

		for (short y = minY; y < maxY; y++)
		{
			builder.addArchitectureCraftFace(up, x, y, z, cut, ColorUtil.applyShade(surfaceColor, cutShade),
				shape.topTexture, shape.topMaterial, skyLight, cutLight, cutNormal);

			for (EDhDirection face : EDhDirection.ALL)
			{
				long neighbor = RenderDataPointUtil.EMPTY_DATA;
				if (face == EDhDirection.UP && y + 1 == maxY && shapeAbove == null && isOpaqueAt(above, y + 1))
				{
					neighbor = above;
				}
				else if (face == EDhDirection.DOWN && y == minY && wholeSpan && shapeBelow == null && isOpaqueAt(below, y - 1))
				{
					neighbor = below;
				}
				else if (face.axis.isHorizontal())
				{
					neighbor = findSolidNeighbor(adjacent[face.compassIndex], y);
				}
				// Solid neighbors hide the bevel's boundary face. Fill the part of their face
				// exposed by the cut, since DH culled that face against the original full cell.
				boolean solidNeighbor = neighbor != RenderDataPointUtil.EMPTY_DATA;
				short boundary = buildBoundary(face, solidCorners, solidNeighbor);
				if (boundary < 0) { continue; }
				EDhDirection visibleFace = solidNeighbor ? face.opposite() : face;
				int color = solidNeighbor ? RenderDataPointUtil.getColor(neighbor) : baseColor;
				byte material = solidNeighbor ? RenderDataPointUtil.getBlockMaterialId(neighbor) : baseMaterial;
				builder.addArchitectureCraftFace(visibleFace, x, y, z, boundary,
					ColorUtil.applyShade(color, level.getShade(visibleFace)), solidNeighbor ? 0 : shape.baseTexture,
					material, skyLight, blockLight, (byte) 0);
			}
		}
	}

	private static long findSolidNeighbor(ColumnRenderView column, int y)
	{
		int i = RoofSlopeGeometry.findOpaqueSpan(column, y);
		if (i < 0) { return RenderDataPointUtil.EMPTY_DATA; }
		long point = column.get(i);
		RoofSurface shape = column.renderArchitectureCraftShapes ? column.getArchitectureCraftShape(i) : null;
		return shape == null || y < RenderDataPointUtil.getYMax(point) - shape.shapeHeight
			? point : RenderDataPointUtil.EMPTY_DATA;
	}

	private static boolean isOpaqueAt(long point, int y)
	{
		return RenderDataPointUtil.doesDataPointExist(point) && RenderDataPointUtil.getAlpha(point) == 255
			&& RenderDataPointUtil.getBlockMaterialId(point) != EDhApiBlockMaterial.AIR.index
			&& RenderDataPointUtil.getYMin(point) <= y && RenderDataPointUtil.getYMax(point) > y;
	}

	/** Return the portion of this cell face occupied by the bevel, or the reverse-facing complement. */
	static short buildBoundary(EDhDirection face, int solidCorners, boolean complement)
	{
		int[][] faceCorners = LodQuadBuilder.DIRECTION_VERTEX_IBO_QUAD[face.faceIndex];
		int faceMask = 0;
		int corners = 0;
		int plane = face.faceIndex & 1;
		for (int i = 0; i < 4; i++)
		{
			int a = faceCorners[i][0];
			int b = faceCorners[i][1];
			int corner;
			switch (face.axis)
			{
				case X: corner = plane | b << 1 | a << 2; break;
				case Y: corner = a | plane << 1 | b << 2; break;
				case Z: corner = a | b << 1 | plane << 2; break;
				default: throw new IllegalArgumentException("Unexpected face axis " + face.axis);
			}
			corners |= corner << (i * 3);
			faceMask |= (solidCorners >>> corner & 1) << i;
		}

		int count = Integer.bitCount(faceMask);
		// Three occupied vertices cut off one triangle. A single vertex covers no face area.
		if (complement)
		{
			faceMask = count < 3 ? 15 : count == 4 ? 0 : 15 ^ (1 << ((Integer.numberOfTrailingZeros(~faceMask) + 2) & 3));
		}
		if (Integer.bitCount(faceMask) < 3) { return -1; }

		int packed = 0;
		int vertex = 0;
		int last = 0;
		for (int i = 0; i < 4; i++)
		{
			int index = complement ? 3 - i : i;
			if ((faceMask & (1 << index)) == 0) { continue; }
			last = corners >>> (index * 3) & 7;
			packed |= last << (vertex++ * 3);
		}
		return (short) (vertex == 3 ? packed | last << 9 : packed);
	}

	private static short packTriangle(int a, int b, int c) { return (short) (a | b << 3 | c << 6 | c << 9); }

	private static byte packNormal(EDhDirection primary, EDhDirection a, EDhDirection b)
	{
		// Angelica's normal table is ordered as Y, Z, X, with negative before positive.
		boolean aIsSecond = a.faceIndex / 2 == (primary.faceIndex / 2 + 1) % 3;
		int second = aIsSecond ? a.faceIndex : b.faceIndex;
		int third = aIsSecond ? b.faceIndex : a.faceIndex;
		return (byte) (8 | (second & 1) | ((third & 1) << 1));
	}
}
