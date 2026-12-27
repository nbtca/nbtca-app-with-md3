package space.nbtca.app.core.model

import kotlinx.serialization.Serializable

@Serializable
data class TicketTimeline(
    val status: String = "",
    val title: String = "",
    val detail: String = "",
    val operator: String = "",
    val timestamp: String = ""
)

@Serializable
data class RepairTicket(
    val id: String = "",
    val title: String = "",
    val deviceType: String = "",
    val description: String = "",
    val status: String = "open",
    val isOwner: Boolean = false,
    val isAssignee: Boolean = false,
    val availableActions: Set<String> = emptySet(),
    val phone: String = "",
    val qq: String = "",
    val size: String = "",
    val photos: List<String> = emptyList(),
    val timeline: List<TicketTimeline> = emptyList(),
    val createdAt: String = "",
    val createdEpoch: Long = 0L,
    val updatedAt: String = "",
    val memberName: String? = null,
    val memberAvatar: String? = null,
    val closedByName: String? = null
) {
    val normStatus: String get() = status.trim().lowercase()

    val isOpen: Boolean get() = normStatus == "open" || normStatus == "pending"
    val isAccepted: Boolean get() = normStatus == "accepted" || normStatus == "repairing"
    val isCommitted: Boolean get() = normStatus == "committed"
    val isClosed: Boolean get() = normStatus == "closed" || normStatus == "completed"
    val isCancelled: Boolean get() = normStatus == "cancelled" || normStatus == "canceled"

    val statusName: String
        get() = when {
            isOpen -> "待受理"
            isAccepted -> "维修中"
            isCommitted -> "待审核"
            isClosed -> "已完成"
            isCancelled -> "已取消"
            else -> status
        }

    val deviceTypeName: String get() = deviceType.ifEmpty { "设备" }

    // V3 的操作权限由当前账号的公开详情返回，不能根据技术员昵称或全局角色推断。
    val canUpdate: Boolean get() = isOwner && "update" in availableActions
    val canCancel: Boolean get() = isOwner && "cancel" in availableActions
    val canCommit: Boolean get() = isAssignee && "commit" in availableActions
    val canDrop: Boolean get() = isAssignee && "drop" in availableActions
    val canViewContact: Boolean get() = "viewContact" in availableActions
}
