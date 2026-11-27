import { request, uploadFile } from './request'
import { BASE_URL } from '@/config/env'

/** 15 套已产出 pptx 的模板（前端选模板用这个） */
export const listPptStyles = () => request({ url: '/api/ppt-template/styles', method: 'GET' })

/** 我上传的模板（自带配色，前端画色卡当封面） */
export const listMyPptTemplates = () => request({ url: '/api/ppt-template/mine', method: 'GET' })

/** 上传一个 pptx，后端把它转成智能体能用的模板 */
export const importPptTemplate = (picked) => {
  const target = (picked && typeof picked === 'object' && ('file' in picked || 'path' in picked))
    ? (picked.file || picked.path)
    : picked
  return uploadFile('/api/ppt-template/import', target, 'file', {})
}

/** 删除自己上传的模板 */
export const deletePptTemplate = (code) => request({ url: '/api/ppt-template/' + code, method: 'DELETE' })

/** 封面图完整地址（静态资源，不带 token） */
export const templateCoverUrl = (cover) => (cover ? BASE_URL() + cover : '')
