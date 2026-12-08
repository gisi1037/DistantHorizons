package com.seibel.distanthorizons.forge17.mixin;

import com.seibel.distanthorizons.core.dataObjects.render.bufferBuilding.LodQuadBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Extends Angelica's existing DH material byte with a secondary normal for diagonal faces. */
@Pseudo
@Mixin(targets = "net.coderbot.iris.pipeline.transform.DHTerrainTransformer", remap = false)
public abstract class MixinAngelicaDhTerrainTransformer
{
	@ModifyArg(method = "injectVertInit", at = @At(value = "INVOKE",
		target = "Lcom/gtnewhorizons/angelica/shadow/org/taumc/glsl/Transformer;injectFunction(Ljava/lang/String;)V"),
		index = 0, require = 0)
	private static String distanthorizons$decodeSlopeNormal(String source)
	{
		String baseNormal = "_vert_normal = irisNormals[int(irisExtra.y)];";
		String baseMaterial = "dhMaterialId = int(irisExtra.x);";
		if (!source.contains(baseNormal) || !source.contains(baseMaterial))
		{
			return source;
		}

		LodQuadBuilder.enablePackedSlopeNormals();
		return source.replace(baseNormal, "_vert_normal = irisNormals[int(irisExtra.y & 7u)];"
			+ " uint dhSlopeAxis = irisExtra.x >> 4u;"
			+ " if (dhSlopeAxis >= 8u) {"
			+ " uint primaryAxis = (irisExtra.y & 7u) / 2u;"
			+ " uint second = ((primaryAxis + 1u) % 3u) * 2u + (dhSlopeAxis & 1u);"
			+ " uint third = ((primaryAxis + 2u) % 3u) * 2u + ((dhSlopeAxis >> 1u) & 1u);"
			+ " _vert_normal = normalize(_vert_normal + irisNormals[int(second)] + irisNormals[int(third)]);"
			+ " } else if (dhSlopeAxis != 0u) { _vert_normal = normalize(_vert_normal + irisNormals[int(dhSlopeAxis) - 1]); }")
			.replace(baseMaterial, "dhMaterialId = int(irisExtra.x & 15u);");
	}
}
