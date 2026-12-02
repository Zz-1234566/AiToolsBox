import { STORAGE_KEYS } from '@/utils/auth'
import { ERROR_CODE, ERROR_MESSAGE } from './errorCode'
import { BASE_URL } from '../config/env'
import { handleBusiness401, handleAuthError } from '../utils/auth-error-handler'

/**
 * 取错误提示文案：**后端 message 优先，缺失时按错误码兜底**。
 *
 * <p>为什么要兜底：后端部分错误分支不填 message（如 Result.fail(code) 不带文案），
 * 此时 `data.message` 是 undefined，直接拿去 showToast 会显示空提示，
 * 而 reject(new Error(undefined)) 的错误信息也是空 —— 用户完全看不懂出了什么事。
 * errorCode.js 的 ERROR_MESSAGE 就是为此准备的（此前定义了但从未接入）。
 *
 * @param {Object} data 后端返回体 { code, message }
 * @param {String} fallback 连错误码也查不到时的兜底文案
 * @returns {String} 可直接展示给用户的中文文案
 */
/** 非 2xx 响应体可能是 JSON 字符串（responseType=text），尽量解析成对象 */
const parseBody = (raw) => {
  if (raw && typeof raw === 'object') return raw
  if (typeof raw === 'string') {
    try { return JSON.parse(raw) } catch (e) { return null }
  }
  return null
}

const resolveErrorMessage = (data, fallback) => {
  if (data && data.message) return data.message
  if (data && data.code !== undefined && data.code !== null) {
    const byCode = ERROR_MESSAGE[data.code]
    if (byCode) return byCode
  }
  return fallback
}

/**
 * 通用请求封装
 * @param {Object} options - { url, method, data, header, responseType }
 * @returns {Promise}
 */
export const request = (options) => {
  return new Promise((resolve, reject) => {
    const token = uni.getStorageSync(STORAGE_KEYS.TOKEN)
    const headers = {
      'Content-Type': 'application/json',
      ...options.header
    }
    if (token) {
      headers['Authorization'] = 'Bearer ' + token
    }

    uni.request({
      url: BASE_URL() + options.url,
      method: options.method || 'GET',
      data: options.data,
      header: headers,
      responseType: options.responseType || 'text',
      success: (res) => {
        if (res.statusCode >= 200 && res.statusCode < 300) {
          const data = res.data
          // 检查业务错误码
          if (data.code === ERROR_CODE.SUCCESS) {
            resolve(data)
          } else if (data.code === 401) {
            const msg = resolveErrorMessage(data, '未登录')
            handleBusiness401(msg)
            reject(new Error(msg))
          } else {
            // 其他业务错误：后端 message 优先，缺失时按错误码兜底
            const msg = resolveErrorMessage(data, '操作失败')
            uni.showToast({ title: msg, icon: 'none' })
            reject(new Error(msg))
          }
        } else if (res.statusCode === 401) {
          handleAuthError('登录已过期，请重新登录')
          reject(new Error('未登录'))
        } else {
          // 非 2xx（如 400 参数校验）优先展示后端 message，而不是统一「请求失败」
          const msg = resolveErrorMessage(parseBody(res.data), '请求失败')
          uni.showToast({ title: msg, icon: 'none' })
          reject(new Error(msg))
        }
      },
      fail: (err) => {
        uni.showToast({ title: '网络请求失败', icon: 'none' })
        reject(err)
      }
    })
  })
}

/**
 * 文件上传请求
 * @param {String} url - 接口路径
 * @param {String} filePath - 本地文件路径
 * @param {String} name - 文件字段名
 * @param {Object} formData - 额外的表单字段（如 prefix），非空时才随请求携带
 * @returns {Promise}
 */
export const uploadFile = (url, filePath, name = 'file', formData = {}) => {
  return new Promise((resolve, reject) => {
    const token = uni.getStorageSync(STORAGE_KEYS.TOKEN)
    const headers = {}
    if (token) {
      headers['Authorization'] = 'Bearer ' + token
    }

    const options = {
      url: BASE_URL() + url,
      name,
      header: headers
    }

    // uni-app H5 端：File/Blob 必须走 file 参数；
    // 若塞进 filePath，会在内部 getRealPath() 调用 filePath.indexOf() 报错 → 上传失败。
    // App/小程序端无 File 对象，filePath 是本地路径字符串，保持原样。
    if (typeof Blob !== 'undefined' && filePath instanceof Blob) {
      options.file = filePath
      options.filePath = filePath.name || 'file'
    } else {
      options.filePath = filePath
    }

    // 仅当 formData 非空时才附带，保证现有调用（如头像上传）行为不变
    if (formData && Object.keys(formData).length > 0) {
      options.formData = formData
    }

    uni.uploadFile({
      ...options,
      success: (res) => {
        if (res.statusCode >= 200 && res.statusCode < 300) {
          // 解析失败也要 reject：否则 Promise 永远不落地，调用方一直转圈
          let data = res.data
          if (typeof data === 'string') {
            try {
              data = JSON.parse(data)
            } catch (e) {
              reject(new Error('上传失败：响应不是合法 JSON'))
              return
            }
          }
          resolve(data)
        } else {
          reject(new Error('上传失败'))
        }
      },
      fail: (err) => {
        uni.showToast({ title: '文件上传失败', icon: 'none' })
        reject(err)
      }
    })
  })
}

/**
 * 文件上传（带 formData，用于 multipart/form-data 且需要额外字段的场景）
 */
export const uploadWithFormData = (url, filePath, formData = {}, name = 'image') => {
  return new Promise((resolve, reject) => {
    const token = uni.getStorageSync(STORAGE_KEYS.TOKEN)
    const header = {}
    if (token) {
      header['Authorization'] = 'Bearer ' + token
    }

    // 同 uploadFile：H5 端 File/Blob 必须走 file 参数，否则内部 getRealPath 报错
    const opts = { url: BASE_URL() + url, name, formData, header }
    if (typeof Blob !== 'undefined' && filePath instanceof Blob) {
      opts.file = filePath
      opts.filePath = filePath.name || 'file'
    } else {
      opts.filePath = filePath
    }

    uni.uploadFile({
      ...opts,
      success: (res) => {
        if (res.statusCode >= 200 && res.statusCode < 300) {
          // remove-bg 返回二进制，不解析 JSON
          if (res.data instanceof ArrayBuffer || typeof res.data === 'object') {
            resolve(res.data)
          } else {
            try {
              resolve(JSON.parse(res.data))
            } catch {
              resolve(res.data)
            }
          }
        } else {
          reject(new Error('上传失败'))
        }
      },
      fail: (err) => {
        reject(err)
      }
    })
  })
}
