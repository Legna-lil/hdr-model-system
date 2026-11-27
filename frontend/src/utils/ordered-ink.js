const SIZE = 320
const PEN_WIDTH = 18

export function inkBounds(strokes) {
  const bounds = { left: Infinity, top: Infinity, right: -Infinity, bottom: -Infinity }
  for (const { points } of strokes) {
    for (const [x, y] of points) {
      bounds.left = Math.min(bounds.left, x)
      bounds.top = Math.min(bounds.top, y)
      bounds.right = Math.max(bounds.right, x)
      bounds.bottom = Math.max(bounds.bottom, y)
    }
  }
  return bounds
}

export function paintOrderedStroke(context, points) {
  context.beginPath()
  const [x, y] = points[0]
  context.moveTo(x, y)
  if (points.length === 1) context.lineTo(x + 0.01, y + 0.01)
  for (let index = 1; index < points.length; index++) context.lineTo(...points[index])
  context.stroke()
}

export function renderOrderedDigit(strokes) {
  const tile = document.createElement('canvas')
  tile.width = tile.height = SIZE
  const context = tile.getContext('2d')
  context.fillStyle = '#fff'
  context.fillRect(0, 0, SIZE, SIZE)
  context.strokeStyle = '#12203a'
  context.lineWidth = PEN_WIDTH
  context.lineCap = context.lineJoin = 'round'

  const { left, top, right, bottom } = inkBounds(strokes)
  const scale = Math.min(1, (SIZE - 20) / (Math.max(right - left, bottom - top) + PEN_WIDTH))
  context.translate(SIZE / 2, SIZE / 2)
  context.scale(scale, scale)
  context.translate(-(left + right) / 2, -(top + bottom) / 2)
  for (const { points } of strokes) paintOrderedStroke(context, points)

  return new Promise((resolve, reject) => {
    tile.toBlob(blob => {
      if (blob) resolve(blob)
      else reject(new Error('无法生成画布图片，请重新书写'))
    }, 'image/png')
  })
}
