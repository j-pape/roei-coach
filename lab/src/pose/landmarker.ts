import { FilesetResolver, PoseLandmarker } from '@mediapipe/tasks-vision'

export type ModelName = 'full' | 'heavy'
export type Delegate = 'CPU' | 'GPU'

export interface LandmarkerConfig {
  model: ModelName
  delegate: Delegate
  numPoses: number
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
  const fileset = await FilesetResolver.forVisionTasks(`${base()}wasm`)
  return PoseLandmarker.createFromOptions(fileset, {
    baseOptions: {
      modelAssetPath: `${base()}models/${MODEL_FILES[cfg.model]}`,
      delegate: cfg.delegate,
    },
    runningMode: 'VIDEO',
    numPoses: cfg.numPoses,
  })
}
