import { request } from './request'

/** 内置正式文档样式（预览和生成共用同一份参数） */
export const listDocStyles = () => request({ url: '/api/doc-style/list', method: 'GET' })
