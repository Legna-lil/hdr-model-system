import { reactive, shallowRef } from 'vue'
import { inkBounds } from '../utils/ordered-ink.js'

const DIGIT_PAUSE = 650
const NEAR_DISTANCE = 24
export const MAX_ORDERED_DIGITS = 8

function belongsToGroup(group, stroke) {
  if (stroke.start - group.strokes.at(-1).end >= DIGIT_PAUSE) return false
  const a = inkBounds(group.strokes)
  const b = inkBounds([stroke])
  const x = Math.max(0, b.left - a.right, a.left - b.right)
  const y = Math.max(0, b.top - a.bottom, a.top - b.bottom)
  return Math.hypot(x, y) <= NEAR_DISTANCE
}

export function useOrderedRecognition(preview, render) {
  const groups = shallowRef([])
  const requests = new Map()
  let timer

  function startStroke() {
    clearTimeout(timer)
  }

  function invalidateGroup(group) {
    requests.get(group)?.abort()
    requests.delete(group)
    group.previewState = 'idle'
    group.prediction = null
  }

  async function previewGroup(group) {
    if (!group || group.previewState !== 'idle') return
    const controller = new AbortController()
    requests.set(group, controller)
    group.previewState = 'pending'
    try {
      const blob = await render(group.strokes)
      if (requests.get(group) !== controller) return
      const prediction = await preview(blob, controller.signal)
      if (requests.get(group) !== controller) return
      group.prediction = prediction
      group.previewState = 'done'
    } catch {
      if (requests.get(group) === controller) group.previewState = 'failed'
    } finally {
      if (requests.get(group) === controller) requests.delete(group)
    }
  }

  function resume() {
    startStroke()
    const last = groups.value.at(-1)
    if (last?.previewState === 'idle') timer = setTimeout(() => previewGroup(last), DIGIT_PAUSE)
  }

  function addStroke(stroke) {
    const last = groups.value.at(-1)
    if (last && belongsToGroup(last, stroke)) {
      invalidateGroup(last)
      last.strokes = [...last.strokes, stroke]
    } else if (groups.value.length === MAX_ORDERED_DIGITS) {
      resume()
      return false
    } else {
      previewGroup(last)
      const group = reactive({ strokes: [stroke], previewState: 'idle', prediction: null })
      groups.value = [...groups.value, group]
    }
    resume()
    return true
  }

  function undo() {
    startStroke()
    const last = groups.value.at(-1)
    if (!last) return
    invalidateGroup(last)
    if (last.strokes.length === 1) groups.value = groups.value.slice(0, -1)
    else last.strokes = last.strokes.slice(0, -1)
    previewGroup(groups.value.at(-1))
  }

  function stopPreviews() {
    startStroke()
    for (const group of requests.keys()) invalidateGroup(group)
  }

  function flushPreviews() {
    startStroke()
    groups.value.forEach(previewGroup)
  }

  function restartPreviews() {
    groups.value.forEach(invalidateGroup)
    flushPreviews()
  }

  function reset() {
    stopPreviews()
    groups.value = []
  }

  return { groups, startStroke, addStroke, resume, undo, stopPreviews, flushPreviews, restartPreviews, reset }
}
