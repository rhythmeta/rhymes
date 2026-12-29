import SwiftUI
import Shared

extension Color {
    init(hex: String) {
        let number = Int64(hex.trimmingCharacters(in: CharacterSet(charactersIn: "#")), radix: 16) ?? 0
        self.init(red: Double(number >> 16 & 255)/255, green: Double(number >> 8 & 255)/255, blue: Double(number & 255)/255)
    }
}

enum ThemeUtils {
    static func difficultyOrder(_ difficulty: String) -> Int {
        switch difficulty.lowercased() {
        case "basic":    return 0
        case "advanced": return 1
        case "expert":   return 2
        case "master":   return 3
        case "remaster": return 4
        default:         return -1
        }
    }
    static func badgeColorForChartType(_ type: String, _ colorScheme: ColorScheme = .light) -> Color {
        let normalizedType = type.lowercased()

        if normalizedType == "dx" {
            return .orange
        }
        if normalizedType.contains("utage") {
            let dark = colorScheme == .dark
            return dark ? Color(hex: "#d6549a") : Color(hex: "#ff69b4")
        }

        return .blue
    }
    nonisolated static func dxStarBadgeHex(_ stars: Int, highContrastOnLight: Bool) -> String {
        switch stars {
        case 1...2: highContrastOnLight ? "196839" : "33bf33"
        case 3...4: highContrastOnLight ? "a14600" : "ff9900"
        case 5...6: highContrastOnLight ? "715900" : "ffd700"
        default: highContrastOnLight ? "61646b" : "b0b3ba"
        }
    }
    nonisolated static func fcColor(_ fc: String) -> Color {
        let low = fc.lowercased()
        if low.contains("ap") { return Color(red: 1.0, green: 0.6, blue: 0.0) }   // gold
        if low.contains("fc") { return Color(red: 0.2, green: 0.75, blue: 0.2) }  // green
        return .secondary
    }
    nonisolated static func fsColor(_ fs: String) -> Color {
        let low = fs.lowercased()
        if low.contains("fsd") || low.contains("fdx") { return Color(red: 0.7, green: 0.3, blue: 1.0) } // purple
        if low.contains("fs") || low.contains("sync") { return Color(red: 0.3, green: 0.5, blue: 1.0) } // blue
        return .secondary
    }
    nonisolated static func canonicalFC(_ fc: String?) -> String? {
        guard let fc else { return nil }

        let normalized = fc.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        switch normalized {
        case "fc+", "fcp": return "fcp"
        case "ap+", "app": return "app"
        case "fc", "ap": return normalized
        case "": return nil
        default: return normalized
        }
    }
    nonisolated static func normalizeFC(_ fc: String) -> String {
        switch canonicalFC(fc) {
        case "app": return "AP+"
        case "ap":  return "AP"
        case "fcp": return "FC+"
        case "fc":  return "FC"
        default:    return fc.uppercased()
        }
    }
    nonisolated static func normalizeFS(_ fs: String) -> String {
        switch fs.lowercased() {
        case "fsdp": return "FDX+"
        case "fsd":  return "FDX"
        case "fsp":  return "FS+"
        case "fs":   return "FS"
        default:     return fs.uppercased()
        }
    }
}

enum RatingUtils {
    static let rankThresholds = ChartDetailsKt.chartRanks.reversed().map { (rank: $0.name, threshold: $0.achievement) }
    static func calculateRating(internalLevel: Double, achievements: Double) -> Int {
        Int(MaiRating.shared.calculate(internalLevel: internalLevel, achievement: achievements, fc: nil, afterCircle: false))
    }
}
