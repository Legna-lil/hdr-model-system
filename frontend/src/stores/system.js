import { defineStore } from 'pinia'
import { ref } from 'vue'
import { api } from '../api'
export const useSystemStore=defineStore('system',()=>{ const online=ref(null); async function check(){try{await api.health();online.value=true}catch{online.value=false}} return {online,check} })
