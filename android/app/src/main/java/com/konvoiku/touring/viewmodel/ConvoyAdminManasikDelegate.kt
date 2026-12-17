package com.konvoiku.touring.viewmodel

import androidx.lifecycle.viewModelScope
import com.konvoiku.touring.data.FirestoreConvoyRepository
import com.konvoiku.touring.data.ManasikGuideData
import com.konvoiku.touring.model.AdminTravelPermissions
import com.konvoiku.touring.model.GlobalAppConfig
import com.konvoiku.touring.model.ManasikCheckInRecord
import com.konvoiku.touring.model.ManasikGuideProgress
import com.konvoiku.touring.model.ManasikGuideType
import com.konvoiku.touring.model.ManasikProgressState
import com.konvoiku.touring.model.ManasikStepItem
import com.konvoiku.touring.model.PlanTier
import com.konvoiku.touring.model.RoomActivityItem
import com.konvoiku.touring.model.RoomActivityMemberProgress
import com.konvoiku.touring.model.StaffAccessRole
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal class ConvoyAdminManasikDelegate(private val vm: ConvoyViewModel) {

    fun isAdminEmailSession(): Boolean {
        val state = vm._uiState.value
        if (vm.isFullAdminSession()) return true
        val activeEmail = state.authUserEmail
            .ifBlank { state.vehicleProfile.email }
            .ifBlank { vm.syncRepo.currentUserEmail() }
        return vm.syncRepo.isAdminEmail(activeEmail)
    }

    fun isVerifiedAdminSession(): Boolean = vm.isFullAdminSession()

    fun startAdminMonitoring() {
        if (!vm.syncRepo.isAvailable()) {
            vm._uiState.update {
                it.copy(
                    isAdminMonitoringLoading = false,
                    adminMonitorError = "Koneksi Firestore belum siap di perangkat. Periksa jaringan internet."
                )
            }
            return
        }
        val fullAdmin = vm.isFullAdminSession()
        val travelAdmin = vm.isTravelAdminSession()
        if (!fullAdmin && !travelAdmin) {
            vm._uiState.update {
                it.copy(
                    isAdminMonitoringLoading = false,
                    isVerifiedAdmin = false,
                    adminMonitorError = "Masuk dengan akun Google terverifikasi Super Admin / Co Super Admin / Admin Travel untuk membuka backend."
                )
            }
            return
        }
        val perms = if (fullAdmin) AdminTravelPermissions.FULL else vm._uiState.value.myStaffAccess.permissions

        stopAdminMonitoring()
        vm._uiState.update {
            it.copy(
                isVerifiedAdmin = fullAdmin,
                isPrimarySuperAdmin = vm.syncRepo.isVerifiedAdminSession(),
                isAdminMonitoringLoading = fullAdmin || perms.convoyMonitor,
                adminMonitorError = null
            )
        }

        if (fullAdmin || perms.convoyMonitor) {
            vm.adminMonitorUnsubscribe = vm.syncRepo.subscribeToAdminMonitoring(
                onPresence = { list ->
                    vm._uiState.update {
                        it.copy(
                            adminPresenceList = list,
                            isAdminMonitoringLoading = false
                        )
                    }
                },
                onRooms = { rooms ->
                    vm._uiState.update {
                        it.copy(
                            adminRooms = rooms,
                            isAdminMonitoringLoading = false
                        )
                    }
                },
                onUsers = { users ->
                    vm._uiState.update {
                        it.copy(
                            adminUsers = users,
                            isAdminMonitoringLoading = false
                        )
                    }
                },
                onSubscriptions = { subsMap ->
                    vm._uiState.update {
                        it.copy(adminSubscriptionsByUid = subsMap)
                    }
                },
                onError = { msg ->
                    vm._uiState.update {
                        it.copy(
                            isAdminMonitoringLoading = false,
                            adminMonitorError = msg
                        )
                    }
                }
            )
        }

        if (fullAdmin) {
            vm.adminStaffUnsubscribe = vm.syncRepo.subscribeToStaffAccessList(
                onUpdate = { list ->
                    vm._uiState.update { it.copy(adminStaffList = list) }
                },
                onError = { msg ->
                    vm._uiState.update { it.copy(tourLeaderFeedback = msg) }
                }
            )
            vm.adminTourLeadersUnsubscribe = vm.syncRepo.subscribeToRegisteredTourLeaders(
                onUpdate = { list ->
                    vm._uiState.update { it.copy(adminTourLeaders = list) }
                },
                onError = { msg ->
                    vm._uiState.update { it.copy(tourLeaderFeedback = msg) }
                }
            )
        }

        if (fullAdmin || perms.storeOrders) {
            vm.adminStoreOrdersUnsubscribe = vm.syncRepo.subscribeToAdminStoreOrders(
                allowVerifiedStaff = true,
                onUpdate = { orders ->
                    vm._uiState.update { it.copy(adminStoreOrders = orders) }
                },
                onError = { msg ->
                    vm._uiState.update { it.copy(storeError = msg) }
                }
            )
        }

        if (fullAdmin || perms.umrahBookings) {
            vm.adminUmrahBookingsUnsubscribe = vm.syncRepo.subscribeToAllUmrahBookings(
                allowVerifiedStaff = true,
                onUpdate = { list ->
                    vm._uiState.update { it.copy(adminUmrahBookings = list) }
                },
                onError = { msg ->
                    vm._uiState.update { it.copy(umrahError = msg) }
                }
            )
        }
    }

    fun adminAssignUserSubscription(targetUid: String, planTier: PlanTier, durationDays: Int) {
        if (!vm.isFullAdminSession() && !(vm.isTravelAdminSession() && vm._uiState.value.myStaffAccess.permissions.convoyMonitor)) return
        val adminUid = vm.syncRepo.currentUid().orEmpty()
        val adminEmail = vm.syncRepo.currentUserEmail().ifBlank { FirestoreConvoyRepository.ADMIN_EMAIL }
        val targetEmail = vm._uiState.value.adminUsers.firstOrNull { it.uid == targetUid }?.email
            ?: vm._uiState.value.adminPresenceList.firstOrNull { it.uid == targetUid }?.email
            ?: ""
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isSavingAdminSubscriptionUid = targetUid, adminMonitorError = null) }
            val result = vm.syncRepo.adminSaveUserSubscription(
                targetUid = targetUid,
                planTier = planTier,
                durationDays = durationDays,
                adminEmail = adminEmail,
                targetEmail = targetEmail,
                adminUid = adminUid
            )
            vm._uiState.update { state ->
                state.copy(
                    isSavingAdminSubscriptionUid = null,
                    adminMonitorError = result.exceptionOrNull()?.let { err ->
                        "Gagal mengatur paket langganan: ${err.localizedMessage ?: err.message ?: "Coba lagi"}"
                    }
                )
            }
        }
    }

    fun stopAdminMonitoring() {
        vm.adminMonitorUnsubscribe?.invoke()
        vm.adminMonitorUnsubscribe = null
        vm.adminTourLeadersUnsubscribe?.invoke()
        vm.adminTourLeadersUnsubscribe = null
        vm.adminStaffUnsubscribe?.invoke()
        vm.adminStaffUnsubscribe = null
        vm.adminStoreOrdersUnsubscribe?.invoke()
        vm.adminStoreOrdersUnsubscribe = null
        vm.adminUmrahBookingsUnsubscribe?.invoke()
        vm.adminUmrahBookingsUnsubscribe = null
        vm._uiState.update { it.copy(isAdminMonitoringLoading = false) }
    }

    fun clearGlobalConfigFeedback() {
        vm._uiState.update { it.copy(globalConfigFeedback = null, tourLeaderFeedback = null) }
    }

    fun saveStaffAccessEntry(
        rawEmail: String,
        rawLabel: String,
        role: StaffAccessRole,
        permissions: AdminTravelPermissions,
        active: Boolean = true
    ) {
        val uid = vm.syncRepo.currentUid()
        if (uid == null || !vm.isFullAdminSession()) {
            vm._uiState.update {
                it.copy(tourLeaderFeedback = "Akses ditolak: perlu akun Super Admin atau Co Super Admin terverifikasi.")
            }
            return
        }
        val cleanEmail = vm.normalizeEmail(rawEmail)
        if (!vm.syncRepo.isValidTourLeaderEmail(cleanEmail)) {
            vm._uiState.update {
                it.copy(tourLeaderFeedback = "Masukkan format email yang valid.")
            }
            return
        }
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isSavingTourLeader = true, tourLeaderFeedback = null) }
            val result = vm.syncRepo.saveStaffAccessEntry(
                adminUid = uid,
                rawEmail = cleanEmail,
                rawLabel = rawLabel,
                role = role,
                permissions = permissions,
                active = active
            )
            vm._uiState.update { state ->
                state.copy(
                    isSavingTourLeader = false,
                    tourLeaderFeedback = if (result.isSuccess) {
                        "Akses $cleanEmail (${role.label}) berhasil disimpan."
                    } else {
                        "Gagal menyimpan akses staff: ${result.exceptionOrNull()?.message ?: "Coba lagi"}"
                    }
                )
            }
        }
    }

    fun removeStaffAccessEntry(accessId: String, email: String) {
        if (!vm.isFullAdminSession()) return
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isSavingTourLeader = true, tourLeaderFeedback = null) }
            val result = vm.syncRepo.removeStaffAccessEntry(accessId)
            vm._uiState.update { state ->
                state.copy(
                    isSavingTourLeader = false,
                    tourLeaderFeedback = if (result.isSuccess) {
                        "Akses staff untuk $email telah dicabut."
                    } else {
                        "Gagal menghapus akses: ${result.exceptionOrNull()?.message ?: "Coba lagi"}"
                    }
                )
            }
        }
    }

    fun addRegisteredTourLeader(rawEmail: String, rawLabel: String) {
        saveStaffAccessEntry(
            rawEmail = rawEmail,
            rawLabel = rawLabel,
            role = StaffAccessRole.MUTAWWIF,
            permissions = AdminTravelPermissions(canCreateRooms = true),
            active = true
        )
    }

    fun removeRegisteredTourLeader(leaderId: String, email: String) {
        removeStaffAccessEntry(leaderId, email)
    }

    fun saveGlobalConfig(config: GlobalAppConfig) {
        val uid = vm.syncRepo.currentUid()
        val canSave = vm.isFullAdminSession() || (vm.isTravelAdminSession() && vm._uiState.value.myStaffAccess.permissions.featureVisibility)
        if (uid == null || !canSave) {
            vm._uiState.update {
                it.copy(globalConfigFeedback = "Akses ditolak: perlu akun Super Admin / Co Super Admin atau izin Fitur & Info.")
            }
            return
        }
        vm.viewModelScope.launch {
            vm._uiState.update { it.copy(isSavingGlobalConfig = true, globalConfigFeedback = null) }
            val result = vm.syncRepo.saveGlobalAppConfig(uid, config)
            vm._uiState.update { state ->
                state.copy(
                    isSavingGlobalConfig = false,
                    globalConfigFeedback = if (result.isSuccess) {
                        "Pengaturan global berhasil disimpan ke backend & langsung diterapkan."
                    } else {
                        "Gagal menyimpan pengaturan: ${result.exceptionOrNull()?.message ?: "Coba lagi"}"
                    }
                )
            }
        }
    }

    fun adminToggleRoomStatus(roomId: String, currentStatus: String) {
        vm.viewModelScope.launch {
            val nextStatus = if (currentStatus == "ACTIVE") "FINISHED" else "ACTIVE"
            val result = vm.syncRepo.adminSetRoomStatus(roomId, nextStatus)
            if (result.isFailure) {
                vm._uiState.update {
                    it.copy(adminMonitorError = "Gagal ubah status room $roomId: ${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    fun adminResolveSos(roomId: String) {
        vm.viewModelScope.launch {
            val result = vm.syncRepo.adminResolveRoomSos(roomId)
            if (result.isFailure) {
                vm._uiState.update {
                    it.copy(adminMonitorError = "Gagal reset SOS room $roomId: ${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    fun adminRemoveRoomMember(roomId: String, memberUid: String) {
        vm.viewModelScope.launch {
            val result = vm.syncRepo.adminRemoveMember(roomId, memberUid)
            if (result.isFailure) {
                vm._uiState.update {
                    it.copy(adminMonitorError = "Gagal mengeluarkan anggota: ${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    fun adminDeleteRoom(roomId: String) {
        vm.viewModelScope.launch {
            val result = vm.syncRepo.adminDeleteRoom(roomId)
            if (result.isFailure) {
                vm._uiState.update {
                    it.copy(adminMonitorError = "Gagal menghapus room $roomId: ${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    // --- Panduan Manasik & GPS Landmark Check-in ---

    private fun manasikStorageKey(email: String): String {
        val clean = vm.normalizeEmail(email).ifBlank { "default" }
        return "manasik_progress_$clean"
    }

    private fun serializeGuideProgressJson(progress: ManasikGuideProgress): JSONObject {
        val completedArr = JSONArray().apply {
            progress.completedStepIds.forEach { put(it) }
        }
        val checkInsObj = JSONObject()
        progress.checkInRecords.forEach { (stepId, rec) ->
            checkInsObj.put(
                stepId,
                JSONObject().apply {
                    put("stepId", rec.stepId)
                    put("landmarkName", rec.landmarkName)
                    put("checkedInAtLabel", rec.checkedInAtLabel)
                    put("distanceMeters", rec.distanceMeters)
                    put("latitude", rec.latitude)
                    put("longitude", rec.longitude)
                }
            )
        }
        return JSONObject().apply {
            put("completedStepIds", completedArr)
            put("checkInRecords", checkInsObj)
            put("updatedAtMs", progress.updatedAtMs)
        }
    }

    private fun parseGuideProgressJson(obj: JSONObject?): ManasikGuideProgress {
        if (obj == null) return ManasikGuideProgress()
        val idsArr = obj.optJSONArray("completedStepIds")
        val ids = mutableListOf<String>()
        if (idsArr != null) {
            for (i in 0 until idsArr.length()) {
                val s = idsArr.optString(i).trim()
                if (s.isNotEmpty()) ids += s
            }
        }
        val checkIns = linkedMapOf<String, ManasikCheckInRecord>()
        val cObj = obj.optJSONObject("checkInRecords")
        if (cObj != null) {
            val keys = cObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val r = cObj.optJSONObject(key) ?: continue
                checkIns[key] = ManasikCheckInRecord(
                    stepId = r.optString("stepId", key),
                    landmarkName = r.optString("landmarkName"),
                    checkedInAtLabel = r.optString("checkedInAtLabel"),
                    distanceMeters = r.optInt("distanceMeters", 0),
                    latitude = r.optDouble("latitude", 21.4225),
                    longitude = r.optDouble("longitude", 39.8262)
                )
            }
        }
        return ManasikGuideProgress(
            completedStepIds = ids.distinct(),
            checkInRecords = checkIns,
            updatedAtMs = obj.optLong("updatedAtMs", 0L)
        )
    }

    fun saveLocalManasikProgress(email: String, state: ManasikProgressState) {
        val root = JSONObject().apply {
            put("umrah", serializeGuideProgressJson(state.umrah))
            put("haji", serializeGuideProgressJson(state.haji))
        }
        vm.profilePrefs.edit().putString(manasikStorageKey(email), root.toString()).apply()
    }

    fun loadLocalManasikProgress(email: String): ManasikProgressState {
        val raw = vm.profilePrefs.getString(manasikStorageKey(email), null)
            ?: vm.profilePrefs.getString("manasik_progress_default", null)
            ?: return ManasikProgressState()
        return runCatching {
            val root = JSONObject(raw)
            ManasikProgressState(
                umrah = parseGuideProgressJson(root.optJSONObject("umrah")),
                haji = parseGuideProgressJson(root.optJSONObject("haji"))
            )
        }.getOrDefault(ManasikProgressState())
    }

    private fun mergeGuideProgress(
        local: ManasikGuideProgress,
        cloud: ManasikGuideProgress
    ): ManasikGuideProgress {
        val useCloudFirst = cloud.updatedAtMs >= local.updatedAtMs
        val primaryIds = if (useCloudFirst) cloud.completedStepIds else local.completedStepIds
        val secondaryIds = if (useCloudFirst) local.completedStepIds else cloud.completedStepIds
        val mergedCheckIns = linkedMapOf<String, ManasikCheckInRecord>().apply {
            putAll(local.checkInRecords)
            putAll(cloud.checkInRecords)
        }
        return ManasikGuideProgress(
            completedStepIds = if (primaryIds.isNotEmpty() || !useCloudFirst) {
                (primaryIds + secondaryIds).distinct()
            } else {
                emptyList()
            },
            checkInRecords = mergedCheckIns,
            updatedAtMs = maxOf(local.updatedAtMs, cloud.updatedAtMs)
        )
    }

    fun mergeManasikProgress(
        local: ManasikProgressState,
        cloud: ManasikProgressState
    ): ManasikProgressState {
        return ManasikProgressState(
            umrah = mergeGuideProgress(local.umrah, cloud.umrah),
            haji = mergeGuideProgress(local.haji, cloud.haji)
        )
    }

    private fun commitManasikGuideProgress(
        guideType: ManasikGuideType,
        updatedGuide: ManasikGuideProgress
    ) {
        val state = vm._uiState.value
        val nextAll = if (guideType == ManasikGuideType.UMRAH) {
            state.manasikProgress.copy(umrah = updatedGuide)
        } else {
            state.manasikProgress.copy(haji = updatedGuide)
        }
        vm._uiState.update { it.copy(manasikProgress = nextAll) }
        val email = state.authUserEmail.ifBlank { state.vehicleProfile.email }
        saveLocalManasikProgress(email, nextAll)
        val uid = vm.syncRepo.currentUid()
        if (uid != null && vm.syncRepo.isAvailable()) {
            vm.viewModelScope.launch {
                vm.syncRepo.saveManasikProgress(uid, guideType, updatedGuide)
            }
        }
    }

    fun toggleManasikStep(guideType: ManasikGuideType, stepId: String) {
        val currentAll = vm._uiState.value.manasikProgress
        val guide = if (guideType == ManasikGuideType.UMRAH) currentAll.umrah else currentAll.haji
        val already = stepId in guide.completedStepIds
        val nextIds = if (already) {
            guide.completedStepIds.filterNot { it == stepId }
        } else {
            (guide.completedStepIds + stepId).distinct()
        }
        val nextCheckIns = if (already) {
            guide.checkInRecords - stepId
        } else {
            guide.checkInRecords
        }
        commitManasikGuideProgress(
            guideType,
            guide.copy(
                completedStepIds = nextIds,
                checkInRecords = nextCheckIns,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    fun checkInManasikStep(
        guideType: ManasikGuideType,
        step: ManasikStepItem,
        userLat: Double,
        userLng: Double
    ): Boolean {
        val proximity = ManasikGuideData.evaluateLandmarkProximity(step, userLat, userLng)
        if (!proximity.isWithinRadius) return false
        val currentAll = vm._uiState.value.manasikProgress
        val guide = if (guideType == ManasikGuideType.UMRAH) currentAll.umrah else currentAll.haji
        val record = ManasikCheckInRecord(
            stepId = step.id,
            landmarkName = proximity.landmark.name,
            checkedInAtLabel = vm.currentClockLabel(),
            distanceMeters = proximity.distanceMeters,
            latitude = userLat,
            longitude = userLng
        )
        commitManasikGuideProgress(
            guideType,
            guide.copy(
                completedStepIds = (guide.completedStepIds + step.id).distinct(),
                checkInRecords = guide.checkInRecords + (step.id to record),
                updatedAtMs = System.currentTimeMillis()
            )
        )
        return true
    }

    fun resetManasikGuide(guideType: ManasikGuideType) {
        commitManasikGuideProgress(
            guideType,
            ManasikGuideProgress(
                completedStepIds = emptyList(),
                checkInRecords = emptyMap(),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    // --- Checklist Kegiatan Umroh Rombongan (Draft & Live Room) ---

    fun addDraftRoomActivity(title: String, timeLabel: String = "", locationNote: String = "") {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        vm._uiState.update { state ->
            if (state.draftRoomActivities.size >= 30) return@update state
            val now = System.currentTimeMillis()
            val newItem = RoomActivityItem(
                id = "act-${now}-${state.draftRoomActivities.size + 1}",
                title = cleanTitle.take(100),
                timeLabel = timeLabel.trim().take(32),
                locationNote = locationNote.trim().take(120),
                orderIndex = state.draftRoomActivities.size,
                createdByUid = vm.syncRepo.currentUid() ?: "leader",
                createdAtMs = now,
                updatedAtMs = now
            )
            state.copy(draftRoomActivities = state.draftRoomActivities + newItem)
        }
    }

    fun removeDraftRoomActivity(activityId: String) {
        vm._uiState.update { state ->
            val updated = state.draftRoomActivities
                .filterNot { it.id == activityId }
                .mapIndexed { idx, item -> item.copy(orderIndex = idx) }
            state.copy(draftRoomActivities = updated)
        }
    }

    fun moveDraftRoomActivity(activityId: String, direction: Int) {
        vm._uiState.update { state ->
            val list = state.draftRoomActivities.toMutableList()
            val idx = list.indexOfFirst { it.id == activityId }
            val target = idx + direction
            if (idx < 0 || target !in list.indices) return@update state
            val moved = list.removeAt(idx)
            list.add(target, moved)
            state.copy(draftRoomActivities = list.mapIndexed { i, item -> item.copy(orderIndex = i) })
        }
    }

    fun applyStarterDraftActivities() {
        val uid = vm.syncRepo.currentUid() ?: "leader"
        vm._uiState.update { state ->
            val existingTitles = state.draftRoomActivities.map { it.title.lowercase(Locale.ROOT) }.toSet()
            val toAdd = ManasikGuideData.createStarterRoomUmrahActivities(uid)
                .filterNot { it.title.lowercase(Locale.ROOT) in existingTitles }
            val combined = (state.draftRoomActivities + toAdd)
                .take(30)
                .mapIndexed { idx, item -> item.copy(orderIndex = idx) }
            state.copy(draftRoomActivities = combined)
        }
    }

    fun addRoomActivity(title: String, timeLabel: String = "", locationNote: String = "") {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        val state = vm._uiState.value
        val room = state.activeRoom ?: run {
            addDraftRoomActivity(cleanTitle, timeLabel, locationNote)
            return
        }
        if (state.roomActivities.size >= 40) return
        val now = System.currentTimeMillis()
        val uid = vm.syncRepo.currentUid() ?: room.leaderUid.ifBlank { "leader" }
        val newItem = RoomActivityItem(
            id = "act-${now}-${state.roomActivities.size + 1}",
            title = cleanTitle.take(100),
            timeLabel = timeLabel.trim().take(32),
            locationNote = locationNote.trim().take(120),
            orderIndex = state.roomActivities.size,
            createdByUid = uid,
            createdAtMs = now,
            updatedAtMs = now
        )
        if (room.isSyncedRoom && vm.syncRepo.isAvailable()) {
            val currentUid = vm.syncRepo.currentUid() ?: return
            vm.viewModelScope.launch {
                vm.syncRepo.addSyncedRoomActivity(
                    roomId = room.roomId,
                    createdByUid = currentUid,
                    activity = newItem.copy(createdByUid = currentUid)
                )
            }
        } else {
            vm._uiState.update { it.copy(roomActivities = it.roomActivities + newItem) }
        }
    }

    fun removeRoomActivity(activityId: String) {
        val state = vm._uiState.value
        val room = state.activeRoom ?: run {
            removeDraftRoomActivity(activityId)
            return
        }
        if (room.isSyncedRoom && vm.syncRepo.isAvailable()) {
            vm.viewModelScope.launch {
                vm.syncRepo.removeSyncedRoomActivity(room.roomId, activityId)
            }
        } else {
            vm._uiState.update { cur ->
                val remaining = cur.roomActivities
                    .filterNot { it.id == activityId }
                    .mapIndexed { idx, item -> item.copy(orderIndex = idx) }
                cur.copy(roomActivities = remaining)
            }
        }
    }

    fun moveRoomActivity(activityId: String, direction: Int) {
        val state = vm._uiState.value
        val room = state.activeRoom ?: run {
            moveDraftRoomActivity(activityId, direction)
            return
        }
        val list = state.roomActivities.toMutableList()
        val idx = list.indexOfFirst { it.id == activityId }
        val target = idx + direction
        if (idx < 0 || target !in list.indices) return
        val itemA = list[idx]
        val itemB = list[target]
        list[idx] = itemB.copy(orderIndex = idx)
        list[target] = itemA.copy(orderIndex = target)
        vm._uiState.update { it.copy(roomActivities = list) }
        if (room.isSyncedRoom && vm.syncRepo.isAvailable()) {
            vm.viewModelScope.launch {
                vm.syncRepo.updateSyncedRoomActivityOrder(room.roomId, itemA.id, target)
                vm.syncRepo.updateSyncedRoomActivityOrder(room.roomId, itemB.id, idx)
            }
        }
    }

    fun applyStarterRoomActivities() {
        val state = vm._uiState.value
        val room = state.activeRoom ?: run {
            applyStarterDraftActivities()
            return
        }
        val uid = vm.syncRepo.currentUid() ?: room.leaderUid.ifBlank { "leader" }
        val existingTitles = state.roomActivities.map { it.title.lowercase(Locale.ROOT) }.toSet()
        val startIndex = state.roomActivities.size
        val toAdd = ManasikGuideData.createStarterRoomUmrahActivities(uid)
            .filterNot { it.title.lowercase(Locale.ROOT) in existingTitles }
            .mapIndexed { idx, item -> item.copy(orderIndex = startIndex + idx) }
        if (toAdd.isEmpty()) return

        if (room.isSyncedRoom && vm.syncRepo.isAvailable()) {
            val currentUid = vm.syncRepo.currentUid() ?: return
            vm.viewModelScope.launch {
                toAdd.forEach { act ->
                    vm.syncRepo.addSyncedRoomActivity(
                        roomId = room.roomId,
                        createdByUid = currentUid,
                        activity = act.copy(createdByUid = currentUid)
                    )
                }
            }
        } else {
            vm._uiState.update { cur ->
                cur.copy(roomActivities = (cur.roomActivities + toAdd).take(40))
            }
        }
    }

    fun toggleRoomActivity(activityId: String) {
        val state = vm._uiState.value
        val room = state.activeRoom ?: return
        val self = room.members.find { it.isCurrentUser }
        val uid = if (room.isSyncedRoom) {
            vm.syncRepo.currentUid() ?: self?.id ?: "self"
        } else {
            self?.id ?: "self"
        }
        val memberName = self?.fullName?.ifBlank { state.vehicleProfile.fullName }
            ?: state.vehicleProfile.fullName.ifBlank { state.authUserName }.ifBlank { "Jamaah" }

        val existing = state.roomActivityProgress[uid] ?: RoomActivityMemberProgress(
            uid = uid,
            memberName = memberName
        )
        val alreadyDone = activityId in existing.completedActivityIds
        val nextIds = if (alreadyDone) {
            existing.completedActivityIds.filterNot { it == activityId }
        } else {
            (existing.completedActivityIds + activityId).distinct()
        }
        val nextTimes = if (alreadyDone) {
            existing.completedAtByActivity - activityId
        } else {
            existing.completedAtByActivity + (activityId to vm.currentClockLabel())
        }
        val updatedEntry = existing.copy(
            uid = uid,
            memberName = memberName,
            completedActivityIds = nextIds,
            completedAtByActivity = nextTimes,
            updatedAtMs = System.currentTimeMillis()
        )
        vm._uiState.update { cur ->
            cur.copy(roomActivityProgress = cur.roomActivityProgress + (uid to updatedEntry))
        }
        if (room.isSyncedRoom && vm.syncRepo.isAvailable()) {
            val firebaseUid = vm.syncRepo.currentUid() ?: return
            vm.viewModelScope.launch {
                vm.syncRepo.saveMemberRoomActivityProgress(
                    roomId = room.roomId,
                    uid = firebaseUid,
                    memberName = memberName,
                    completedIds = nextIds,
                    completedAtByActivity = nextTimes
                )
            }
        }
    }
}
