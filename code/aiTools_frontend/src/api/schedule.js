import { request } from './request'

/** 个人日程 */
export const scheduleListApi = (from, to) =>
  request({ url: '/api/schedule/list', method: 'GET', data: { from, to } })

export const scheduleUpcomingApi = (limit = 5) =>
  request({ url: '/api/schedule/upcoming', method: 'GET', data: { limit } })

export const scheduleSaveApi = (payload) =>
  request({ url: '/api/schedule/save', method: 'POST', data: payload })

export const scheduleDeleteApi = (id) =>
  request({ url: `/api/schedule/${id}`, method: 'DELETE' })
