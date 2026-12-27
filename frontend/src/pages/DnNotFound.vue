<template>
  <div class="dn-page">
    <DnPageHeader title="页面不存在" description="未找到对应的龙之谷管理页面" />
    <el-card shadow="never" class="block-card">
      <el-result icon="warning" title="404" sub-title="未找到对应的页面，请检查地址或从菜单重新进入。">
        <template #extra>
          <el-button type="primary" @click="goHome">返回概览</el-button>
        </template>
      </el-result>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { useRouter } from 'vue-router'
import DnPageHeader from '@/components/DnPageHeader.vue'

const router = useRouter()

function goHome(): void {
  void router.replace('/dashboard')
}
</script>
