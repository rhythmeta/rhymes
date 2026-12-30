import Foundation
import Shared

/// Turns SDGA protocol codes into wording the import page can show.
nonisolated enum SdgaErrorText {
  static func message(for error: Error) -> String {
    let code: String?
    if let error = error as? ScoreImportError {
      code = error.code
    } else {
      code = ((error as NSError).kotlinException as? KotlinThrowable)?.message
    }
    return message(forCode: code)
  }

  static func message(forCode code: String?) -> String {
    let value = code ?? ""
    switch value {
    case "sdga_not_configured":
      return L10n.text("当前客户端缺少国际服配置。")
    case "sdga_invalid_credential":
      return L10n.text("无法识别凭据，请输入 16 位 IDm 或 20 位 Access Code。")
    case "sdga_pmm_required":
      return L10n.text("此 IDm 还需要填写 16 位 PMm。")
    case "sdga_no_access_code":
      return L10n.text("AiMeDB 没有找到该卡对应的 Access Code。请检查 IDm 和 PMm，或确认卡片已注册国际服。")
    case "sdga_no_account_no_uid":
      return L10n.text("未找到该 Access Code 对应的账号。请检查 20 位数字；如果卡片有 M1 UID，请填写。")
    case "sdga_no_account":
      return L10n.text("该卡片没有关联账号。")
    case "sdga_locked":
      return L10n.text("该卡片已被锁定或封禁。")
    case "sdga_no_response":
      return L10n.text("AiMeDB 已接受连接但没有响应。当前网络出口可能被拒绝，或节点屏蔽了 22345 端口。")
    case "sdga_network", "sdga_bad_response", "sdga_timeout", "sdga_crypto":
      return L10n.text("无法连接 AiMeDB。如开启代理，请让 aime.naominet.jp 直连，或使用允许 TCP 22345 的节点。")
    case "game_network":
      return L10n.text("无法连接国际服游戏服务器，请检查网络或代理。")
    case "game_empty_response":
      return L10n.text("服务器返回了空响应，通常是当前网络出口被地区限制。")
    case "game_bad_response":
      return L10n.text("服务器返回的数据格式异常。")
    case "sdga_no_cabinet":
      return L10n.text("所选地区没有可用机台。")
    case "game_account_already_logged_in", "game_login_100":
      return L10n.text("玩家仍在线机台登录中，请结束游戏后稍候再试。")
    case "sdga_no_saved_credential":
      return L10n.text("没有已保存的凭据，请重新输入。")
    case "game_preview_error":
      return L10n.text("获取玩家信息失败，请稍后再试。")
    case "game_pagination_stalled", "game_pagination_limit":
      return L10n.text("获取成绩失败，请稍后再试。")
    case "profile_ineligible":
      return L10n.text("请选择 maimai 国际服档案。")
    default:
      if value.hasPrefix("game_empty_text_") {
        return L10n.text("服务器返回了空响应，通常是当前网络出口被地区限制。")
      }
      if value.hasPrefix("game_login_") {
        let code = value.replacingOccurrences(of: "game_login_", with: "")
        return L10n.format("登录失败（代码 @1），请稍后再试。", "\(code)")
      }
      if value.hasPrefix("game_bad_json_") {
        return L10n.text("服务器返回的数据格式异常。")
      }
      if value.hasPrefix("game_http_") {
        return L10n.text("服务器返回异常，请稍后再试。")
      }
      return L10n.text("请检查网络、卡片凭据和机台地区后重试。")
    }
  }
}
