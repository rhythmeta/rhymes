package org.rhythmeta.rhymes.core.ml.mai

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.core.ml.ScanFiles

class OnnxSessionFactory(
    private val modelStore: ScanFiles,
) {
    private val environment = OrtEnvironment.getEnvironment()

    suspend fun create(model: VisionModel): OrtSession = withContext(Dispatchers.IO) {
        val modelFile = modelStore.file(model.asset.filename)
        val options = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
			options.use { options ->
				environment.createSession(modelFile.path, options)
			}
    }

    suspend fun textCharactersFile() = modelStore.file(ModelAsset.TextCharacters.filename)
}
