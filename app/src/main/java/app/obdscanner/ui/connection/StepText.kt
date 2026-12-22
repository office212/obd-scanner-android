package app.obdscanner.ui.connection

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.obdscanner.R
import app.obdscanner.obd.InitStep
import app.obdscanner.obd.elm.ObdProtocol
import app.obdscanner.session.ConnectionState
import app.obdscanner.session.WaitKind

// Connection steps in the user's language. Steps keep English text for the shareable debug report; the screen maps
// their ids and keys to string resources here. Explicit maps (not getIdentifier) so resource shrinking keeps them.

@Composable
fun stepTitleById(id: String?, args: List<String> = emptyList(), fallback: String = ""): String = when (id) {
    "sim" -> stringResource(R.string.step_title_sim)
    "wifi" -> stringResource(R.string.step_title_wifi)
    "tcp" -> stringResource(R.string.step_title_tcp, args.firstOrNull() ?: "")
    "lost" -> stringResource(R.string.step_title_lost)
    "atz" -> stringResource(R.string.step_title_atz)
    "ate0" -> stringResource(R.string.step_title_ate0)
    "atl0" -> stringResource(R.string.step_title_atl0)
    "ats0" -> stringResource(R.string.step_title_ats0)
    "ath0" -> stringResource(R.string.step_title_ath0)
    "atat1" -> stringResource(R.string.step_title_atat1)
    "atsp0" -> stringResource(R.string.step_title_atsp0)
    "atrv" -> stringResource(R.string.step_title_atrv)
    "search" -> stringResource(R.string.step_title_search)
    "protocol" -> stringResource(R.string.step_title_protocol)
    "pids" -> stringResource(R.string.step_title_pids)
    "vin" -> stringResource(R.string.step_title_vin)
    else -> fallback
}

@Composable
fun stepTitle(s: InitStep): String = stepTitleById(s.id, s.args, s.title)

@Composable
fun stepResponse(s: InitStep): String = when (s.responseKey) {
    "sim" -> stringResource(R.string.step_resp_sim)
    "wifi_off" -> stringResource(R.string.step_resp_wifi_off)
    "wifi_none" -> stringResource(R.string.step_resp_wifi_none)
    "wifi_bound_ssid" -> stringResource(R.string.step_resp_wifi_bound_ssid, s.args.firstOrNull() ?: "")
    "wifi_bound" -> stringResource(R.string.step_resp_wifi_bound)
    "tcp_ok" -> stringResource(R.string.step_resp_tcp_ok)
    "lost" -> stringResource(R.string.step_resp_lost)
    "na" -> stringResource(R.string.step_resp_na)
    "pids" -> stringResource(R.string.step_resp_pids, s.args.getOrElse(0) { "?" }, s.args.getOrElse(1) { "?" })
    "vin_none" -> stringResource(R.string.step_resp_vin_none)
    "protocol" -> s.args.getOrElse(0) { "" } + " = " + protocolLabel(runCatching { ObdProtocol.valueOf(s.args[1]) }.getOrNull())
    // Raw adapter text (e.g. "ATZ | ELM327 v2.1") is shown as the adapter sent it.
    else -> if (s.response == "(no answer)") stringResource(R.string.step_resp_no_answer) else s.response
}

@Composable
fun stepHint(s: InitStep): String? = when (s.hintKey) {
    "wifi_off" -> stringResource(R.string.step_hint_wifi_off)
    "wifi_none" -> stringResource(R.string.step_hint_wifi_none)
    "tcp_configured" -> stringResource(R.string.step_hint_tcp_configured)
    "atz_no_answer" -> stringResource(R.string.step_hint_atz_no_answer)
    "atrv_low" -> stringResource(R.string.step_hint_atrv_low)
    "search_no_answer" -> stringResource(R.string.step_hint_search_no_answer)
    "search_bus_init" -> stringResource(R.string.step_hint_search_bus_init)
    "search_unexpected" -> stringResource(R.string.step_hint_search_unexpected, s.args.firstOrNull() ?: "")
    else -> s.hint
}

@Composable
fun protocolLabel(p: ObdProtocol?): String = stringResource(
    when (p) {
        ObdProtocol.J1850_PWM -> R.string.proto_J1850_PWM
        ObdProtocol.J1850_VPW -> R.string.proto_J1850_VPW
        ObdProtocol.ISO_9141_2 -> R.string.proto_ISO_9141_2
        ObdProtocol.ISO_14230_4_KWP_5BAUD -> R.string.proto_ISO_14230_4_KWP_5BAUD
        ObdProtocol.ISO_14230_4_KWP_FAST -> R.string.proto_ISO_14230_4_KWP_FAST
        ObdProtocol.ISO_15765_4_CAN_11_500 -> R.string.proto_ISO_15765_4_CAN_11_500
        ObdProtocol.ISO_15765_4_CAN_29_500 -> R.string.proto_ISO_15765_4_CAN_29_500
        ObdProtocol.ISO_15765_4_CAN_11_250 -> R.string.proto_ISO_15765_4_CAN_11_250
        ObdProtocol.ISO_15765_4_CAN_29_250 -> R.string.proto_ISO_15765_4_CAN_29_250
        ObdProtocol.SAE_J1939 -> R.string.proto_SAE_J1939
        ObdProtocol.USER1_CAN -> R.string.proto_USER1_CAN
        ObdProtocol.USER2_CAN -> R.string.proto_USER2_CAN
        ObdProtocol.AUTO, null -> R.string.proto_AUTO
    },
)

/** Why the app is waiting to retry, in the user's language. */
@Composable
fun waitReason(w: ConnectionState.Waiting, steps: List<InitStep>): String = when (w.kind) {
    WaitKind.VEHICLE_ASLEEP -> stringResource(R.string.wait_vehicle_asleep)
    WaitKind.CONNECTION_LOST -> stringResource(R.string.wait_connection_lost)
    WaitKind.STEP_FAILED -> {
        val failed = steps.lastOrNull { !it.ok && it.id == w.failedStepId }
        stringResource(R.string.wait_step_failed, failed?.let { stepTitle(it) } ?: stepTitleById(w.failedStepId, fallback = "?"))
    }
    WaitKind.ERROR -> stringResource(R.string.wait_error)
}
