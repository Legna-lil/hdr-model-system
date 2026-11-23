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
export const api = { health:()=>http.get('/health'), dashboard:()=>http.get('/dashboard/summary', { timeout: 25000 }), models:()=>http.get('/models'), tasks:()=>http.get('/training/tasks'), task:id=>http.get('/training/tasks/'+encodeURIComponent(id)), users:search=>http.get('/users',{params:{search}}), statistics:scope=>http.get('/statistics/summary', { params: { scope } }), register:data=>http.post('/auth/register', data), login:data=>http.post('/auth/login', data) }

export function predictDigit(file, signal, sequence = false) {
  const form = new FormData()
  form.append('file', file, 'digit.png')
  return http.post(sequence ? '/recognition/predict-sequence' : '/recognition/predict', form, { signal, timeout: 20000 })
}

export const getTrainingOptions = () => http.get('/training/options')
export const getCurrentUser = () => http.get('/auth/me')
export const getRecognitionRecords = (page, size, filters = {}) => {
  const params = { page, size }
  if (filters.model) params.model = filters.model
  if (filters.clientType) params.clientType = filters.clientType
  if (filters.success !== '' && filters.success != null) params.success = filters.success
  return http.get('/recognition/records', { params })
}
export const getRecognitionRecordFilters = () => http.get('/recognition/record-filters')
export const clearRecognitionRecords = token => http.delete('/recognition/records', { headers: { Authorization: `Bearer ${token}` } })
export const changePassword = data => http.post('/auth/password', data)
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
