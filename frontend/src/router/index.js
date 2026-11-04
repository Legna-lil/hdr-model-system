import { createRouter, createWebHistory } from 'vue-router'
import AdminLayout from '../layouts/AdminLayout.vue'
export const pages = [
 ['dashboard','系统概览','Overview'],['training','模型训练','Training'],['monitor','训练监控','Monitor'],['models','模型管理','Models'],['recognition','数字识别','Recognition'],['users','用户管理','Users'],['statistics','统计分析','Statistics']
]
const views = import.meta.glob('../views/*.vue')
export default createRouter({ history: createWebHistory(), routes: [{path:'/',component:AdminLayout,children:[{path:'',redirect:'/dashboard'},...pages.map(([path,title,file])=>({path,meta:{title},component:views['../views/'+file+'.vue']}))]},{path:'/login',component:views['../views/Login.vue']},{path:'/register',component:views['../views/Register.vue']},{path:'/:pathMatch(.*)*',redirect:'/dashboard'}] })
