package org.rhythmeta.rhymes.mai

enum class VisionModel(val asset: ModelAsset) {
    ScoreReader(ModelAsset.ScoreReader),
    RegionDetector(ModelAsset.RegionDetector),
    ScreenClassifier(ModelAsset.ScreenClassifier),
    TextRecognizer(ModelAsset.TextRecognizer),
}
