import { FilesetResolver, PoseLandmarker } from '@mediapipe/tasks-vision'

export type ModelName = 'full' | 'heavy'
export type Delegate = 'CPU' | 'GPU'

export type RunningMode = 'VIDEO' | 'IMAGE'

export interface LandmarkerConfig {
  /** VIDEO volgt tussen frames (stateful); IMAGE detecteert elk frame los. */
  runningMode?: RunningMode
  model: ModelName
  delegate: Delegate
  numPoses: number
  /** Drempel (0..1) voor persoondetectie, aanwezigheid en volgen; standaard 0.5 (MediaPipe). */
  minConfidence?: number
  /** Map met de WASM-bestanden (zonder slash aan het eind); standaard `<BASE_URL>wasm`. De website zet hier zijn eigen pad. */
  wasmDir?: string
  /** Volledig pad naar het modelbestand; standaard `<BASE_URL>models/<bestand>`. */
  modelUrl?: string
  /** Het model al in het geheugen (bijv. met voortgang gedownload); gaat voor `modelUrl`. */
  modelBuffer?: Uint8Array
}

export const MODEL_FILES: Record<ModelName, string> = {
  full: 'pose_landmarker_full.task',
  heavy: 'pose_landmarker_heavy.task',
}

export const modelDisplayName = (m: ModelName): string => `pose_landmarker_${m}`

const base = (): string => import.meta.env.BASE_URL

/**
 * Maakt een nieuwe PoseLandmarker in VIDEO-modus. Model en WASM worden van dezelfde origin
 * geladen (public/models en public/wasm, zie scripts/fetch-models.mjs): geen CDN.
 * Per analyse-run een nieuwe instantie, want MediaPipe eist oplopende tijdstempels per instantie.
 * De aanroeper sluit de instantie met `close()`.
 */
export async function createLandmarker(cfg: LandmarkerConfig): Promise<PoseLandmarker> {
  const fileset = await FilesetResolver.forVisionTasks(cfg.wasmDir ?? `${base()}wasm`)
  return PoseLandmarker.createFromOptions(fileset, {
    baseOptions: {
      ...(cfg.modelBuffer
        ? { modelAssetBuffer: cfg.modelBuffer }
        : { modelAssetPath: cfg.modelUrl ?? `${base()}models/${MODEL_FILES[cfg.model]}` }),
      delegate: cfg.delegate,
    },
    runningMode: cfg.runningMode ?? 'VIDEO',
    numPoses: cfg.numPoses,
    minPoseDetectionConfidence: cfg.minConfidence ?? 0.5,
    minPosePresenceConfidence: cfg.minConfidence ?? 0.5,
    minTrackingConfidence: cfg.minConfidence ?? 0.5,
  })
}
