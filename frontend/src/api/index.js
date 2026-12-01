import axios from 'axios'
import { auth } from '../stores/auth.js'
const http = axios.create({ baseURL: '/api', timeout: 15000 })
http.interceptors.request.use(config => {
  const token = auth.getToken()
  if (token && !config.headers.Authorization && !['/auth/login', '/auth/register', '/health'].includes(config.url)) config.headers.Authorization = `Bearer ${token}`
  return config
})
http.interceptors.response.use(response => { if (response.data.code !== 200) return Promise.reject(new Error(response.data.message)); return response.data.data }, error => {
  const sent = error.config?.headers?.Authorization
  if (error.response?.status === 401 && sent?.startsWith('Bearer ')) auth.clear(sent.slice(7))
  const message = new Error(error.response?.data?.message || '无法连接后端，请确认 Spring Boot 已在 localhost:8080 启动后重试。')
  message.status = error.response?.status
  return Promise.reject(message)
})
export const api = { health:()=>http.get('/health'), dashboard:()=>http.get('/dashboard/summary', { timeout: 25000 }), models:()=>http.get('/models'), tasks:()=>http.get('/training/tasks'), task:id=>http.get('/training/tasks/'+encodeURIComponent(id)), users:search=>http.get('/users',{params:{search}}), statistics:scope=>http.get('/statistics/summary', { params: { scope } }), resources:()=>http.get('/system/resources'), register:data=>http.post('/auth/register', data), login:data=>http.post('/auth/login', data) }

function uploadDigit(path, file, signal) {
  const form = new FormData()
  form.append('file', file, 'digit.png')
  return http.post(path, form, { signal, timeout: 20000 })
}

export function predictDigit(file, signal, sequence = false) {
  return uploadDigit(sequence ? '/recognition/predict-sequence' : '/recognition/predict', file, signal)
}

export const predictScatteredDigits = (file, signal) => uploadDigit('/recognition/predict-scattered', file, signal)

export const previewDigit = (file, signal) => uploadDigit('/recognition/preview', file, signal)

export function predictOrderedDigits(files, submissionId, signal) {
  const form = new FormData()
  for (const [index, file] of files.entries()) form.append('files', file, `digit-${index + 1}.png`)
  form.append('submissionId', submissionId)
  return http.post('/recognition/predict-ordered', form, { signal, timeout: 30000 })
}

export const getTrainingOptions = () => http.get('/training/options')
export async function uploadTrainingDataset(file, name, validateOnly) {
  const trimmedName = name.trim()
  if (!trimmedName || trimmedName.length > 64) throw new Error('请输入 1–64 个字符的数据集名称')
  if (!file || !/\.zip$/i.test(file.name)) throw new Error('请选择 ZIP 文件')
  if (file.size > 10 * 1024 * 1024) throw new Error('ZIP 文件不能超过 10 MiB')

  const form = new FormData()
  form.append('file', file)
  form.append('name', trimmedName)
  form.append('validateOnly', String(validateOnly))
  return http.post('/training/datasets', form, { timeout: 60000 })
}
export const getCurrentUser = () => http.get('/auth/me')
export const getRecognitionRecords = (page, size, filters = {}) => {
  const params = { page, size }
  if (filters.model) params.model = filters.model
  if (filters.clientType) params.clientType = filters.clientType
  if (filters.success !== '' && filters.success != null) params.success = filters.success
  return http.get('/recognition/records', { params })
}
export const getRecognitionRecordFilters = () => http.get('/recognition/record-filters')
export const verifyRecognition = (id, correct) =>
  http.post('/recognition/records/' + encodeURIComponent(id) + '/verify', { correct })
export const clearRecognitionRecords = token => http.delete('/recognition/records', { headers: { Authorization: `Bearer ${token}` } })
export const changePassword = data => http.post('/auth/password', data)
export const updateProfile = data => http.put('/auth/profile', data)
export const deactivateAccount = (data, token) => http.post('/auth/deactivate', data, { headers: { Authorization: `Bearer ${token}` } })
export const deactivateUser = (id, token) => http.delete('/users/' + encodeURIComponent(id), { headers: { Authorization: `Bearer ${token}` } })
export const createTrainingJob = parameters => http.post('/training/jobs', parameters)
export const getTrainingJobs = () => http.get('/training/jobs')
export const getTrainingJob = id => http.get('/training/jobs/' + encodeURIComponent(id))
export const cancelTrainingJob = id => http.post('/training/jobs/' + encodeURIComponent(id) + '/cancel')
export const pauseTrainingJob = id => http.post('/training/jobs/' + encodeURIComponent(id) + '/pause')
export const resumeTrainingJob = id => http.post('/training/jobs/' + encodeURIComponent(id) + '/resume')
export const createTrainingSnapshot = (id, source) => http.post('/training/jobs/' + encodeURIComponent(id) + '/snapshots', { source })

export const activateModel = id => http.post('/models/' + encodeURIComponent(id) + '/activate', null, { timeout: 30000 })
export const deleteModel = id => http.delete('/models/' + encodeURIComponent(id))

export const listAdminDatasets = () => http.get('/admin/datasets')
export const createAdminDataset = name => http.post('/admin/datasets', { name })
export const getAdminDatasetImages = (id, { split, page, size, label = 'all' }) =>
  http.get('/admin/datasets/' + encodeURIComponent(id) + '/images', { params: { split, page, size, label } })
export function uploadAdminDatasetImages(id, { split, label, files }) {
  const form = new FormData()
  form.append('split', split)
  form.append('label', String(label))
  for (const file of files) form.append('files', file, file.name)
  return http.post('/admin/datasets/' + encodeURIComponent(id) + '/images', form, { timeout: 120000 })
}
export const deleteAdminDatasetImages = (id, split, names) =>
  http.delete('/admin/datasets/' + encodeURIComponent(id) + '/images', { data: { split, names } })
