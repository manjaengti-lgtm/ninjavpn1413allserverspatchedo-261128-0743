package app.ninjavpn.android.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.ninjavpn.android.model.DnsMode
import app.ninjavpn.android.model.Protocol

/** Readable name of a protocol, e.g. "Automatic". */
val Protocol.label: String
    @Composable get() = stringResource(labelRes)

/** One-line explanation shown under a protocol. */
val Protocol.note: String
    @Composable get() = stringResource(noteRes)
