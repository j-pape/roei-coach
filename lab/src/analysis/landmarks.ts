/** Indices van MediaPipe Pose (33 punten). */
export const LM = {
  nose: 0,
  leftShoulder: 11,
  rightShoulder: 12,
  leftElbow: 13,
  rightElbow: 14,
  leftWrist: 15,
  rightWrist: 16,
  leftHip: 23,
  rightHip: 24,
  leftKnee: 25,
  rightKnee: 26,
  leftAnkle: 27,
  rightAnkle: 28,
  leftHeel: 29,
  rightHeel: 30,
  leftFootIndex: 31,
  rightFootIndex: 32,
} as const

export const LANDMARK_COUNT = 33

export interface SideIndices {
  shoulder: number
  elbow: number
  wrist: number
  hip: number
  knee: number
  ankle: number
  heel: number
  footIndex: number
}

export const SIDE_INDICES = {
  left: {
    shoulder: LM.leftShoulder,
    elbow: LM.leftElbow,
    wrist: LM.leftWrist,
    hip: LM.leftHip,
    knee: LM.leftKnee,
    ankle: LM.leftAnkle,
    heel: LM.leftHeel,
    footIndex: LM.leftFootIndex,
  },
  right: {
    shoulder: LM.rightShoulder,
    elbow: LM.rightElbow,
    wrist: LM.rightWrist,
    hip: LM.rightHip,
    knee: LM.rightKnee,
    ankle: LM.rightAnkle,
    heel: LM.rightHeel,
    footIndex: LM.rightFootIndex,
  },
} as const satisfies Record<'left' | 'right', SideIndices>

/** Skeletverbindingen per zijde, voor de stick-figure. */
export const SIDE_CHAIN: readonly (readonly [keyof SideIndices, keyof SideIndices])[] = [
  ['footIndex', 'heel'],
  ['heel', 'ankle'],
  ['ankle', 'knee'],
  ['knee', 'hip'],
  ['hip', 'shoulder'],
  ['shoulder', 'elbow'],
  ['elbow', 'wrist'],
]
