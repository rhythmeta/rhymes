import CoreImage
import Metal
import Shared
import UIKit

/// Decoded once per preview. Aliases reference the same GPU texture, including the laser frames.
nonisolated final class OngekiArt: @unchecked Sendable {
    let device: MTLDevice
    let indices = IosOngekiTextures()
    let hud: [String: CGImage]
    let textures: [MTLTexture]
    let pipelines: [MTLRenderPipelineState]
    let jacket: CGImage?

    init(jacketData: Data?) throws {
        guard let gpu = MTLCreateSystemDefaultDevice(), let root = Bundle.main.resourceURL,
              let white = ChuniChartMetalRenderer.makeSolidTexture(device: gpu, r: 255, g: 255, b: 255, a: 255)
        else { throw CocoaError(.fileReadUnknown) }
        device = gpu
        pipelines = try OngekiMetalRenderer.pipelines(device: gpu)
        jacket = jacketData.flatMap { UIImage(data: $0)?.cgImage }
        let directory = root.appending(path: "ongeki/play")
        let aliases = try JSONDecoder().decode([String: String].self,
            from: Data(contentsOf: directory.appending(path: "aliases.json")))
        var images = [String: CGImage]()
        let files = try FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)
        for file in files where file.pathExtension == "png" {
            guard let image = UIImage(contentsOfFile: file.path(percentEncoded: false))?.cgImage else {
                throw CocoaError(.fileReadCorruptFile)
            }
            images[file.deletingPathExtension().lastPathComponent] = image
        }
        hud = images.filter { $0.key.hasPrefix("hud_") }
        images = images.filter { !$0.key.hasPrefix("hud_") }
        images["stage400101"] = UIImage(contentsOfFile: root.appending(path: "ongeki/stage400101.webp").path(percentEncoded: false))?.cgImage
        let ci = CIContext(mtlDevice: gpu, options: [.workingColorSpace: NSNull()])
        guard let wall = images["fd_sidewall"] else { throw CocoaError(.fileReadCorruptFile) }
        let rotated = CIImage(cgImage: wall).oriented(.left)
        images["fd_sidewall"] = ci.createCGImage(rotated, from: rotated.extent)
        for name in ["nt_ex_red", "nt_ex_flick", "nt_ex_vio", "nt_ex_pur", "nt_exhold_vio", "nt_exhold_pur"] {
            guard let mask = images[name] else { throw CocoaError(.fileReadCorruptFile) }
            let source = CIImage(cgImage: mask)
            let glow = Self.tinted(source.applyingGaussianBlur(sigma: 10 * 0.57735 + 0.5), 0xffffa000)
            images[name + "_glow"] = ci.createCGImage(glow, from: source.extent)
        }
        let bounds = CGRect(x: 0, y: 0, width: 448, height: 2464)
        var warning = CIImage.empty()
        for (name, columns, rows, tint) in [
            ("FX_Prepare_Line", 1, 1, UInt32(0x48ff6700)),
            ("FX_Prepare_Line2", 1, 70, 0x30ff8500),
            ("FX_Laser_01Prepare_Line_Border", 7, 77, 0xeaffaa17)
        ] {
            guard let mask = images[aliases[name] ?? name] else { throw CocoaError(.fileReadCorruptFile) }
            let tile = CIImage(cgImage: mask).applyingFilter("CIAffineTile", parameters: [
                "inputTransform": NSValue(cgAffineTransform: CGAffineTransform(
                    scaleX: bounds.width / CGFloat(columns * mask.width),
                    y: bounds.height / CGFloat(rows * mask.height)))
            ]).cropped(to: bounds)
            warning = Self.tinted(tile, tint).composited(over: warning)
        }
        images["warning"] = ci.createCGImage(warning, from: bounds)
        guard images["warning"] != nil, images["stage400101"] != nil else { throw CocoaError(.fileReadCorruptFile) }
        var loaded = [white]
        var ids = [String: Int32]()
        for (name, image) in images {
            guard let texture = ChuniChartMetalRenderer.makeTexture(device: gpu, from: image) else {
                throw CocoaError(.fileReadUnknown)
            }
            ids[name] = Int32(loaded.count)
            loaded.append(texture)
        }
        for (name, target) in aliases {
            guard let id = ids[target] else { throw CocoaError(.fileReadCorruptFile) }
            ids[name] = id
        }
        textures = loaded
        for (name, index) in ids {
            let image = loaded[Int(index)]
            indices.register(name: name, index: index, width: Int32(image.width), height: Int32(image.height))
        }
    }

    private static func tinted(_ image: CIImage, _ argb: UInt32) -> CIImage {
        func channel(_ shift: Int) -> CGFloat { CGFloat((argb >> shift) & 255) / 255 }
        let zero = CIVector(x: 0, y: 0, z: 0, w: 0)
        // CIColorMatrix operates on unpremultiplied components.
        return image.applyingFilter("CIColorMatrix", parameters: [
            "inputRVector": zero, "inputGVector": zero, "inputBVector": zero,
            "inputAVector": CIVector(x: 0, y: 0, z: 0, w: channel(24)),
            "inputBiasVector": CIVector(x: channel(16), y: channel(8), z: channel(0), w: 0)
        ])
    }
}
