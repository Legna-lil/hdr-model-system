export function validateUpload(file) {
  if (!file || !['image/png', 'image/jpeg'].includes(file.type)) throw new Error('请选择 PNG 或 JPEG 图片')
  if (!file.size || file.size > 10 * 1024 * 1024) throw new Error('图片须非空且不超过 10 MB')
}

export function imagePlacement(width, height, size = 320) {
  if (width < 1 || height < 1 || width > 4096 || height > 4096) throw new Error('图片宽高须在 1–4096 像素之间')
  const scale = size / Math.max(width, height)
  return { x: (size - width * scale) / 2, y: (size - height * scale) / 2, width: width * scale, height: height * scale }
}
