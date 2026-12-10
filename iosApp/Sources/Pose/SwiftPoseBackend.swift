import CoreVideo
import Foundation
import MediaPipeTasksVision
import Shared

// MediaPipe PoseLandmarker in Swift (fase 9c-2), achter de Kotlin-interfaces `IosPoseBackend` / `IosPoseBackendFactory` (zie IosPose.kt in :shared).
// Het model (`pose_landmarker_full.task` of `pose_landmarker_heavy.task`) staat in de app-bundle (door de CI opgehaald met een SHA-256-controle, niet in git).
// Instellingen gelijk aan Android (PoseRunner): drempels 0,5; VIDEO-modus met oplopende tijdstempels voor de analyse van de roeier, IMAGE-modus voor losse beelden;
// CPU-delegate als standaard, GPU alleen op verzoek en alleen op een echt toestel, met terugval op CPU.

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
    /// Hergebruikt zolang de uitsnede even groot blijft (zoals de Bitmap op Android).
    private var buffer: CVPixelBuffer?
    private var bufferWidth = 0
    private var bufferHeight = 0
    private var reportedError = false

    init?(modelName: String, video: Bool, numPoses: Int, preferGpu: Bool) {
        guard let path = Bundle.main.path(forResource: modelName, ofType: "task") else {
            print("POSE_INIT model ontbreekt in de bundle: \(modelName).task")
            return nil
        }
        var made: PoseLandmarker?
        var used = "CPU"
        #if targetEnvironment(simulator)
        let gpuAllowed = false // de simulator heeft geen bruikbare GPU-delegate voor MediaPipe
        #else
        let gpuAllowed = preferGpu
        #endif
        if gpuAllowed {
            do {
                made = try makeLandmarker(modelPath: path, video: video, numPoses: numPoses, delegate: .GPU)
                used = "GPU"
            } catch {
                print("POSE_INIT GPU-delegate niet beschikbaar, terugval op CPU: \(error)")
                used = "CPU (GPU-terugval)"
            }
        }
        if made == nil {
            do {
                made = try makeLandmarker(modelPath: path, video: video, numPoses: numPoses, delegate: .CPU)
            } catch {
                print("POSE_INIT mislukt: \(error)")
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
                    throw NSError(domain: "RoeiCoach", code: Int(status), userInfo: [NSLocalizedDescriptionKey: "CVPixelBufferCreate mislukt (\(status))"])
                }
                buffer = created
                bufferWidth = w
                bufferHeight = h
            }
            guard let pb = buffer else { return [] }
            // ARGB-Int's van Kotlin (little-endian) zijn BGRA in het geheugen: rij voor rij kopiëren (bytesPerRow kan groter zijn dan w * 4)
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
            var out: [PoseLandmark] = []
            out.reserveCapacity(result.landmarks.count * 33)
            for pose in result.landmarks {
                for lm in pose {
                    out.append(PoseLandmark(x: lm.x, y: lm.y, z: lm.z, visibility: lm.visibility?.floatValue ?? 0))
                }
            }
            return out
        } catch {
            if !reportedError { print("POSE_DETECT mislukt: \(error)"); reportedError = true }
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
