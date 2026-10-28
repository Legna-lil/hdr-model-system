import axios from 'axios'
const http = axios.create({ baseURL: '/api', timeout: 8000 })
http.interceptors.response.use(response => { if (response.data.code !== 200) return Promise.reject(new Error(response.data.message)); return response.data.data }, error => Promise.reject(new Error(error.response?.data?.message || '无法连接后端，请确认 Spring Boot 已在 localhost:8080 启动后重试。')))
export const api = { health:()=>http.get('/health'), dashboard:()=>http.get('/dashboard/summary'), models:()=>http.get('/models'), tasks:()=>http.get('/training/tasks'), task:id=>http.get('/training/tasks/'+id), users:search=>http.get('/users',{params:{search}}), statistics:()=>http.get('/statistics/summary') }
