package me.kavishdevar.librepods.billing

import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PurchasesResult
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayPurchaseQueryTest {
    private fun query(code: Int) = PurchasesResult(
        BillingResult.newBuilder().setResponseCode(code).build(), emptyList()
    )

    @Test fun failedQueriesCannotReplaceAnExistingPurchaseSnapshot() {
        for (code in listOf(BillingResponseCode.SERVICE_DISCONNECTED, BillingResponseCode.SERVICE_UNAVAILABLE,
            BillingResponseCode.NETWORK_ERROR, BillingResponseCode.ERROR)) {
            assertNull(query(code).confirmedPurchases())
        }
    }

    @Test fun successfulEmptyQueryStillClearsThePreviousSnapshot() {
        assertTrue(query(BillingResponseCode.OK).confirmedPurchases()?.isEmpty() == true)
    }
}
