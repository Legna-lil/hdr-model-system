<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
const canvas=ref(null);let context,drawing=false
function clear(){context.fillStyle='#fff';context.fillRect(0,0,320,320);drawing=false}
function point(e){const rect=canvas.value.getBoundingClientRect();return [(e.clientX-rect.left)*320/rect.width,(e.clientY-rect.top)*320/rect.height]}
function start(e){drawing=true;canvas.value.setPointerCapture(e.pointerId);context.beginPath();const [x,y]=point(e);context.moveTo(x,y);context.lineTo(x+0.01,y+0.01);context.stroke()}
function move(e){if(!drawing)return;context.lineTo(...point(e));context.stroke()}
onMounted(()=>{context=canvas.value.getContext('2d');context.strokeStyle='#17243d';context.lineWidth=18;context.lineCap='round';context.lineJoin='round';clear()})
</script>
<template><div class="two-columns"><section class="panel"><h3>手写输入</h3><p class="muted">在画布中使用鼠标或触控笔书写一个数字（0–9）</p><div class="canvas-wrap"><canvas ref="canvas" width="320" height="320" aria-label="手写数字输入画布" @pointerdown="start" @pointermove="move" @pointerup="drawing=false" @pointercancel="drawing=false" @lostpointercapture="drawing=false"/></div><div class="canvas-actions"><el-button @click="clear">清空画布</el-button><el-button type="primary" @click="ElMessage.info('Python 推理服务尚未接入，当前不会返回识别结果。')">识别（未接入）</el-button></div></section><section class="panel"><h3>识别结果</h3><el-empty description="等待接入真实推理服务"/><el-descriptions :column="1" border><el-descriptions-item label="预测数字">—</el-descriptions-item><el-descriptions-item label="置信度">—</el-descriptions-item><el-descriptions-item label="分类概率">暂无真实推理数据</el-descriptions-item></el-descriptions><p class="muted">画布内容仅保存在浏览器内存；当前不会上传图片或生成演示预测。</p></section></div></template>
