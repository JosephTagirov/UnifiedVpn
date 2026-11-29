package org.olcbox.app.ui.features.home.components
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.olcbox.app.ui.localization.AppText as Text

@Composable
fun RelayStatus(
    isActive: Boolean,
    isLoading: Boolean = false,
    requiresSetup: Boolean = false,
    modifier: Modifier = Modifier,
    profileCount: Int = 0,
    waitingForVpnEntry: Boolean = false
) {
 val routeReady = isActive && !isLoading && !waitingForVpnEntry
 val (title, description) = when {
    isLoading -> "Connecting..." to "The channel is starting"
    routeReady -> "Connected" to "Your connection is protected"
    isActive -> "Waiting for a VPN entry" to "Direct routing is available for selected services"
    requiresSetup -> "Add your first profile" to "Use a link, QR or file"
    else -> "Ready to connect" to "Choose a profile below"
 }
 Surface(modifier=modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.primaryContainer){
  Row(Modifier.padding(horizontal=20.dp,vertical=18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
   Icon(if(routeReady)Icons.Rounded.VerifiedUser else Icons.Outlined.Shield,null,tint=MaterialTheme.colorScheme.onPrimaryContainer,modifier=Modifier.size(22.dp))
   Column(Modifier.weight(1f)){
    Text(title,style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.onPrimaryContainer)
    Text(description,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha=.76f))
   }
   if(profileCount>0)Text(profileCount.toString().padStart(2,'0'),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Medium,color=MaterialTheme.colorScheme.onPrimaryContainer)
  }
 }
}
