import { request } from './request'

/** 站内通知 */
export const notificationListApi = (limit = 20, offset = 0, unreadOnly = false) =>
  request({
    url: '/api/notification/list',
    method: 'GET',
    data: unreadOnly ? { limit, offset, unreadOnly: true } : { limit, offset }
  })

export const notificationUnreadCountApi = () =>
  request({ url: '/api/notification/unread-count', method: 'GET' })

export const notificationReadApi = (id) =>
  request({ url: `/api/notification/${id}/read`, method: 'POST' })

export const notificationReadAllApi = () =>
  request({ url: '/api/notification/read-all', method: 'POST' })

export const notificationDeleteApi = (id) =>
  request({ url: `/api/notification/${id}`, method: 'DELETE' })
