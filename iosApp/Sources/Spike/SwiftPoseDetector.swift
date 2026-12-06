import Foundation
import MediaPipeTasksVision
import Shared
import UIKit

// HAALBAARHEIDSPROEF (fase 9b-1a), spike A: MediaPipe PoseLandmarker in Swift, achter de Kotlin-interface `PoseDetector`.
// Wegwerpcode: laadt het model uit de app-bundle, herkent één persoon in een beeldbestand en geeft 33 punten terug.
final class SwiftPoseDetector: NSObject, PoseDetector {
    private let landmarker: PoseLandmarker?

    override init() {
        var made: PoseLandmarker?
        do {
            let options = PoseLandmarkerOptions()
            guard let model = Bundle.main.path(forResource: "pose_landmarker_full", ofType: "task") else {
                print("POSE_INIT model ontbreekt in de bundle")
                landmarker = nil
                super.init()
                return
            }
            options.baseOptions.modelAssetPath = model
            options.baseOptions.delegate = .CPU // CPU; zie docs/fase-9b-plan.md voor de GPU-bevindingen
            options.runningMode = .image
            options.numPoses = 1
            made = try PoseLandmarker(options: options)
        } catch {
            print("POSE_INIT mislukt: \(error)")
        }
        landmarker = made
        super.init()
    }

    func detect(imagePath: String) -> [PoseLandmark]? {
        guard let landmarker = landmarker else { print("POSE_DETECT geen landmarker"); return nil }
        guard let uiImage = UIImage(contentsOfFile: imagePath) else { print("POSE_DETECT beeld niet te laden: \(imagePath)"); return nil }
        do {
            let mpImage = try MPImage(uiImage: uiImage)
            let result = try landmarker.detect(image: mpImage)
            guard let pose = result.landmarks.first else { print("POSE_DETECT geen persoon gevonden"); return nil }
            return pose.map { PoseLandmark(x: $0.x, y: $0.y, z: $0.z, visibility: $0.visibility?.floatValue ?? 0) }
        } catch {
            print("POSE_DETECT mislukt: \(error)")
            return nil
        }
    }
}
