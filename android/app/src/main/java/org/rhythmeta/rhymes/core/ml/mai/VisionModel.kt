package org.rhythmeta.rhymes.core.ml.mai

enum class VisionModel(val asset: ModelAsset) {
    ScoreReader(ModelAsset.ScoreReader),
    RegionDetector(ModelAsset.RegionDetector),
    ScreenClassifier(ModelAsset.ScreenClassifier),
    TextRecognizer(ModelAsset.TextRecognizer),
}
