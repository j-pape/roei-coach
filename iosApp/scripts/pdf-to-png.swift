// Turns every page of every PDF in a folder into a PNG (for the CI: the report PDFs of the fake sessions are kept as images with the screenshots).
// Usage: swift pdf-to-png.swift <folder> [scale]   (scale 2 = 144 dpi)
import Foundation
import CoreGraphics
import ImageIO

let args = CommandLine.arguments
guard args.count >= 2 else { print("usage: pdf-to-png.swift <folder> [scale]"); exit(2) }
let dir = args[1]
let scale = CGFloat(args.count > 2 ? (Double(args[2]) ?? 2.0) : 2.0)

let files = try FileManager.default.contentsOfDirectory(atPath: dir).filter { $0.hasSuffix(".pdf") }.sorted()
if files.isEmpty { print("no PDF files in \(dir)"); exit(1) }
for file in files {
    guard let doc = CGPDFDocument(URL(fileURLWithPath: dir + "/" + file) as CFURL) else { print("cannot open \(file)"); exit(1) }
    let size = (try? FileManager.default.attributesOfItem(atPath: dir + "/" + file)[.size] as? Int) ?? 0
    print("\(file): \(doc.numberOfPages) pages, \(size) bytes")
    for n in 1...max(1, doc.numberOfPages) {
        guard let page = doc.page(at: n) else { continue }
        let box = page.getBoxRect(.mediaBox)
        let w = Int(box.width * scale), h = Int(box.height * scale)
        guard let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { continue }
        ctx.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1))
        ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))
        ctx.scaleBy(x: scale, y: scale)
        ctx.drawPDFPage(page)
        guard let image = ctx.makeImage() else { continue }
        let name = String(file.dropLast(4)) + String(format: "-p%02d.png", n)
        guard let dest = CGImageDestinationCreateWithURL(URL(fileURLWithPath: dir + "/" + name) as CFURL, "public.png" as CFString, 1, nil) else { continue }
        CGImageDestinationAddImage(dest, image, nil)
        CGImageDestinationFinalize(dest)
    }
}
