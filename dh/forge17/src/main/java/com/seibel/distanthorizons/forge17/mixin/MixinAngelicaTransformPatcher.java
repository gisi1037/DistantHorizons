package com.seibel.distanthorizons.forge17.mixin;

import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.forge17.modAccessor.IrisAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** Tune the compatible DH terrain shader at load time while preserving its coverage and depth tests. */
@Pseudo
@Mixin(targets = "net.coderbot.iris.pipeline.transform.TransformPatcher", remap = false)
public abstract class MixinAngelicaTransformPatcher
{
	@ModifyArgs(method = "patchDHTerrain", at = @At(value = "INVOKE",
		target = "Lnet/coderbot/iris/pipeline/transform/TransformPatcher;transform(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Lnet/coderbot/iris/pipeline/transform/parameter/Parameters;)Ljava/util/Map;"),
		require = 0)
	private static void distanthorizons$adjustTerrain(Args args)
	{
		String vertex = args.get(0);
		String fragment = args.get(4);
		if (!isComplementaryTerrain(fragment)) { return; }

		if (Config.Client.Advanced.Graphics.Quality.smoothComplementaryLodTransition.get())
		{
			fragment = adjustComplementaryTerrain(fragment);
			IrisAccessor.markShaderTerrainShading();
		}

		String entry = "void main() {";
		String lighting = "    DoLighting(color,";
		if (vertex != null && vertex.contains(entry) && fragment.contains(entry) && fragment.contains(lighting))
		{
			args.set(0, vertex.replace(entry, "flat out float dhLabPbrGloss;\n" + entry
				+ "\n    dhLabPbrGloss = float(irisExtra.y >> 3u) / 31.0;"));
			fragment = fragment.replace(entry, "flat in float dhLabPbrGloss;\n" + entry)
				.replace(lighting, "    smoothnessG = max(smoothnessG, dhLabPbrGloss);\n" + lighting);
		}
		args.set(4, fragment);
	}

	private static String adjustComplementaryTerrain(String fragment)
	{
		String orderedDither = "Bayer64(gl_FragCoord.xy)";
		String fakeTexture = "0.6 * noiseFactor";
		if (!isComplementaryTerrain(fragment)) { return fragment; }
		// Interleaved gradient noise uses a finer screen-space distribution than the ordered matrix.
		// Leave the shader's alpha threshold, TAA sequencing, and fade range intact.
		return fragment.replace(orderedDither,
				"fract(52.9829189 * fract(dot(floor(gl_FragCoord.xy), vec2(0.06711056, 0.00583715))))")
			.replace(fakeTexture, "0.15 * noiseFactor");
	}

	private static boolean isComplementaryTerrain(String fragment)
	{
		return fragment != null && fragment.contains("Bayer64(gl_FragCoord.xy)")
			&& fragment.contains("0.6 * noiseFactor")
			&& fragment.contains("smoothstep(far * 0.4, far * 0.6, lengthCylinder)")
			&& fragment.contains("vec4(glColor.rgb, 1.0)");
	}
}
