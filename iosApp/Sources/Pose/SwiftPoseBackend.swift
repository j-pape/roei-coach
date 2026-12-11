import CoreImage
import CoreVideo
import Foundation
import MediaPipeTasksVision
import Shared

// MediaPipe PoseLandmarker in Swift (phase 9c-2), behind the Kotlin interfaces `IosPoseBackend` / `IosPoseBackendFactory` (see IosPose.kt in :shared).
// The model (`pose_landmarker_full.task` or `pose_landmarker_heavy.task`) is in the app bundle (fetched by CI with a SHA-256 check, not in git).
// Settings equal to Android (PoseRunner): thresholds 0.5; VIDEO mode with increasing timestamps for the rider analysis, IMAGE mode for single images;
// CPU delegate by default, GPU only on request and only on a real device, falling back to CPU.

private func makeLandmarker(modelPath: String, video: Bool, numPoses: Int, delegate: Delegate) throws -> PoseLandmarker {
    let options = PoseLandmarkerOptions()
    options.baseOptions.modelAssetPath = modelPath
    options.baseOptions.delegate = delegate
    options.runningMode = video ? .video : .image
    options.numPoses = numPoses
    options.minPoseDetectionConfidence = 0.5
    options.minPosePresenceConfidence = 0.5
    options.minTrackingConfidence = 0.5
    return try PoseLandmarker(options: options)
}

final class SwiftPoseBackend: NSObject, IosPoseBackend {
    private let landmarker: PoseLandmarker
    private let video: Bool
    private(set) var delegateUsed: String
    /// Reused as long as the crop keeps the same size (like the Bitmap on Android).
    private var buffer: CVPixelBuffer?
    private var bufferWidth = 0
    private var bufferHeight = 0
    private var reportedError = false
    /// Diagnostics for the CI (`-dumpcrops YES`): log the first calls and write the first crops as PNG to the temp folder, to check crop, colours and orientation by eye.
    private let dump = UserDefaults.standard.bool(forKey: "dumpcrops")
    private var calls = 0
    private static var dumped = 0

    init?(modelName: String, video: Bool, numPoses: Int, preferGpu: Bool) {
        guard let path = Bundle.main.path(forResource: modelName, ofType: "task") else {
            print("POSE_INIT model missing from the bundle: \(modelName).task")
            return nil
        }
        var made: PoseLandmarker?
        var used = "CPU"
        #if targetEnvironment(simulator)
        let gpuAllowed = false // the simulator has no usable GPU delegate for MediaPipe
        #else
        let gpuAllowed = preferGpu
        #endif
        if gpuAllowed {
            do {
                made = try makeLandmarker(modelPath: path, video: video, numPoses: numPoses, delegate: .GPU)
                used = "GPU"
            } catch {
                print("POSE_INIT GPU delegate not available, falling back to CPU: \(error)")
                used = "CPU (GPU fallback)"
            }
        }
        if made == nil {
            do {
                made = try makeLandmarker(modelPath: path, video: video, numPoses: numPoses, delegate: .CPU)
            } catch {
                print("POSE_INIT failed: \(error)")
                return nil
            }
        }
        self.landmarker = made!
        self.video = video
        self.delegateUsed = used
        super.init()
        print("POSE_INIT model=\(modelName) video=\(video) numPoses=\(numPoses) delegate=\(used)")
    }

    func detect(pixels: UnsafeMutableRawPointer?, width: Int32, height: Int32, timestampMs: Int64) -> [PoseLandmark] {
        guard let pixels = pixels else { return [] }
        let w = Int(width)
        let h = Int(height)
        do {
            if buffer == nil || bufferWidth != w || bufferHeight != h {
                var pb: CVPixelBuffer?
                let status = CVPixelBufferCreate(kCFAllocatorDefault, w, h, kCVPixelFormatType_32BGRA, nil, &pb)
                guard status == kCVReturnSuccess, let created = pb else {
                    throw NSError(domain: "RoeiCoach", code: Int(status), userInfo: [NSLocalizedDescriptionKey: "CVPixelBufferCreate failed (\(status))"])
                }
                buffer = created
                bufferWidth = w
                bufferHeight = h
            }
            guard let pb = buffer else { return [] }
            // Kotlin ARGB Ints (little-endian) are BGRA in memory: copy row by row (bytesPerRow can be larger than w * 4)
            CVPixelBufferLockBaseAddress(pb, [])
            if let dst = CVPixelBufferGetBaseAddress(pb) {
                let dstStride = CVPixelBufferGetBytesPerRow(pb)
                let srcStride = w * 4
                if dstStride == srcStride {
                    memcpy(dst, pixels, srcStride * h)
                } else {
                    for row in 0..<h {
                        memcpy(dst + row * dstStride, pixels + row * srcStride, srcStride)
                    }
                }
            }
            CVPixelBufferUnlockBaseAddress(pb, [])

            let image = try MPImage(pixelBuffer: pb)
            let result: PoseLandmarkerResult
            if video {
                result = try landmarker.detect(videoFrame: image, timestampInMilliseconds: Int(timestampMs))
            } else {
                result = try landmarker.detect(image: image)
            }
            calls += 1
            if dump && calls <= 12 {
                print("POSE_DETECT call=\(calls) video=\(video) size=\(w)x\(h) ts=\(timestampMs) persons=\(result.landmarks.count)")
                if SwiftPoseBackend.dumped < 8 {
                    SwiftPoseBackend.dumped += 1
                    let ci = CIImage(cvPixelBuffer: pb)
                    if let png = CIContext().pngRepresentation(of: ci, format: .BGRA8, colorSpace: CGColorSpaceCreateDeviceRGB()) {
                        try? png.write(to: URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent("crop-\(SwiftPoseBackend.dumped)-\(video ? "video" : "image")-\(w)x\(h).png"))
                    }
                }
            }
            var out: [PoseLandmark] = []
            out.reserveCapacity(result.landmarks.count * 33)
            for pose in result.landmarks {
                for lm in pose {
                    out.append(PoseLandmark(x: lm.x, y: lm.y, z: lm.z, visibility: lm.visibility?.floatValue ?? 0))
                }
            }
            return out
        } catch {
            if !reportedError { print("POSE_DETECT failed: \(error)"); reportedError = true }
            return []
        }
    }

    func close() {
        buffer = nil
    }
}

final class SwiftPoseBackendFactory: NSObject, IosPoseBackendFactory {
    func create(modelName: String, video: Bool, numPoses: Int32, preferGpu: Bool) -> IosPoseBackend? {
        SwiftPoseBackend(modelName: modelName, video: video, numPoses: Int(numPoses), preferGpu: preferGpu)
    }
}
