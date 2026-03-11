param(
    [Parameter(Mandatory = $true)]
    [string]$BaseUrl,

    [Parameter(Mandatory = $true)]
    [string]$AdminToken,

    [Parameter(Mandatory = $true)]
    [string]$TenantAdminEmail,

    [Parameter(Mandatory = $true)]
    [string]$GlobalAdminEmail,

    [string]$TenantAdminToken = "",
    [string]$GlobalAdminToken = "",
    [string]$StripeWebhookSecret = "",
    [string]$CrawlSeed = "https://example.com/",
    [string]$CrawlTerm = "example",
    [switch]$SkipCertificateCheck
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($BaseUrl)) {
    throw "BaseUrl is required."
}
$BaseUrl = $BaseUrl.TrimEnd("/")

function Write-Step([string]$Message) {
    Write-Host ""
    Write-Host "==> $Message" -ForegroundColor Cyan
}

function Write-Ok([string]$Message) {
    Write-Host "  [OK] $Message" -ForegroundColor Green
}

function Write-Warn([string]$Message) {
    Write-Host "  [WARN] $Message" -ForegroundColor Yellow
}

function Assert-True([bool]$Condition, [string]$Message) {
    if (-not $Condition) {
        throw "Assertion failed: $Message"
    }
}

function ConvertTo-JsonBody($Body) {
    if ($null -eq $Body) {
        return $null
    }
    return ($Body | ConvertTo-Json -Depth 30)
}

function Invoke-Api {
    param(
        [Parameter(Mandatory = $true)][string]$Method,
        [Parameter(Mandatory = $true)][string]$Path,
        [object]$Body = $null,
        [hashtable]$Headers = @{},
        [Microsoft.PowerShell.Commands.WebRequestSession]$Session = $null,
        [switch]$AllowFailure
    )

    $uri = "$BaseUrl$Path"
    $json = ConvertTo-JsonBody $Body

    $invokeParams = @{
        Method      = $Method
        Uri         = $uri
        Headers     = $Headers
        ErrorAction = "Stop"
        TimeoutSec  = 180
    }
    if ($null -ne $Session) {
        $invokeParams["WebSession"] = $Session
    }
    if ($null -ne $json) {
        $invokeParams["ContentType"] = "application/json"
        $invokeParams["Body"] = $json
    }
    if ($SkipCertificateCheck.IsPresent) {
        $invokeParams["SkipCertificateCheck"] = $true
    }

    try {
        $response = Invoke-RestMethod @invokeParams
        return [pscustomobject]@{
            ok     = $true
            status = 200
            body   = $response
        }
    } catch {
        $status = 0
        if ($_.Exception.Response -and $_.Exception.Response.StatusCode) {
            $status = [int]$_.Exception.Response.StatusCode
        }
        $raw = $_.ErrorDetails.Message
        $parsed = $null
        if ($raw -and ($raw.TrimStart().StartsWith("{") -or $raw.TrimStart().StartsWith("["))) {
            try {
                $parsed = $raw | ConvertFrom-Json
            } catch {
                $parsed = $null
            }
        }
        if (-not $AllowFailure.IsPresent) {
            throw "HTTP $status $Method $Path failed. Body: $raw"
        }
        return [pscustomobject]@{
            ok     = $false
            status = $status
            body   = $parsed
            raw    = $raw
        }
    }
}

function New-StripeSignatureHeader {
    param(
        [Parameter(Mandatory = $true)][string]$Payload,
        [Parameter(Mandatory = $true)][string]$Secret
    )
    $timestamp = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
    $signed = "$timestamp.$Payload"
    $hmac = New-Object System.Security.Cryptography.HMACSHA256
    $hmac.Key = [System.Text.Encoding]::UTF8.GetBytes($Secret)
    $hashBytes = $hmac.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($signed))
    $signature = -join ($hashBytes | ForEach-Object { $_.ToString("x2") })
    return "t=$timestamp,v1=$signature"
}

function Get-TokenFromPreviewLink([string]$PreviewLink) {
    if ([string]::IsNullOrWhiteSpace($PreviewLink)) {
        return ""
    }
    try {
        $uri = [System.Uri]$PreviewLink
        $query = [System.Web.HttpUtility]::ParseQueryString($uri.Query)
        return [string]$query["token"]
    } catch {
        return ""
    }
}

function Start-PortalSession {
    param(
        [Parameter(Mandatory = $true)][string]$Email,
        [string]$ManualToken = ""
    )

    $session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    $requestLink = Invoke-Api -Method "POST" -Path "/portal/auth/request-link" -Body @{ email = $Email } -Session $session

    $token = ""
    if ($requestLink.body -and $requestLink.body.previewLink) {
        $token = Get-TokenFromPreviewLink -PreviewLink ([string]$requestLink.body.previewLink)
    }
    if ([string]::IsNullOrWhiteSpace($token)) {
        $token = $ManualToken
    }
    if ([string]::IsNullOrWhiteSpace($token)) {
        throw "No token available for $Email. Provide manual token parameter."
    }

    $consume = Invoke-Api -Method "POST" -Path "/portal/auth/consume" -Body @{ token = $token } -Session $session
    Assert-True ($consume.body.authenticated -eq $true) "Portal session should be authenticated for $Email."
    $me = Invoke-Api -Method "GET" -Path "/portal/me" -Session $session
    Assert-True ($me.body.authenticated -eq $true) "Portal /me should be authenticated for $Email."

    return [pscustomobject]@{
        session = $session
        profile = $me.body
    }
}

$adminHeaders = @{
    "X-Admin-Token" = $AdminToken
}

$suffix = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
$tenantId = [guid]::NewGuid().Guid
$memberEmail = "tenant-member+$suffix@example.com"
$outsiderEmail = "outsider+$suffix@example.com"

Write-Step "Preparando entidades de teste (tenant + owners)"
$tenantAdminCustomer = Invoke-Api -Method "POST" -Path "/billing/customers" -Headers $adminHeaders -Body @{
    owner = $TenantAdminEmail
    tenantId = $tenantId
    planId = "pro"
}
$tenantMemberCustomer = Invoke-Api -Method "POST" -Path "/billing/customers" -Headers $adminHeaders -Body @{
    owner = $memberEmail
    tenantId = $tenantId
    planId = "basic"
}
$outsiderCustomer = Invoke-Api -Method "POST" -Path "/billing/customers" -Headers $adminHeaders -Body @{
    owner = $outsiderEmail
    planId = "basic"
}
Assert-True (-not [string]::IsNullOrWhiteSpace($tenantAdminCustomer.body.customerId)) "Tenant admin customer must have customerId."
Write-Ok "Customers criados/atualizados."

Write-Step "Fluxo 1: checkout.session.completed => fulfillment automático"
$eventId = "evt_smoke_$suffix"
$webhookPayloadObject = @{
    id = $eventId
    type = "checkout.session.completed"
    data = @{
        object = @{
            customer = "cus_smoke_$suffix"
            expires_at = [DateTimeOffset]::UtcNow.AddMinutes(30).ToUnixTimeSeconds()
            metadata = @{
                customerId = $tenantAdminCustomer.body.customerId
                planId = "pro"
            }
        }
    }
}
$webhookPayload = $webhookPayloadObject | ConvertTo-Json -Depth 20
$webhookHeaders = @{}
if (-not [string]::IsNullOrWhiteSpace($StripeWebhookSecret)) {
    $webhookHeaders["Stripe-Signature"] = New-StripeSignatureHeader -Payload $webhookPayload -Secret $StripeWebhookSecret
}
$webhook = Invoke-Api -Method "POST" -Path "/billing/webhooks/stripe" -Headers $webhookHeaders -Body ($webhookPayloadObject)
Assert-True ($webhook.body.accepted -eq $true) "Webhook should be accepted."
$fulfillment = Invoke-Api -Method "GET" -Path "/billing/fulfillment?eventId=$eventId" -Headers $adminHeaders
Assert-True (($fulfillment.body.status -eq "SUCCESS")) "Fulfillment status should be SUCCESS."
Assert-True (-not [string]::IsNullOrWhiteSpace($fulfillment.body.apiKeyId)) "Fulfillment should produce or bind API key."
$apiKeys = Invoke-Api -Method "GET" -Path "/apikeys?owner=$([uri]::EscapeDataString($TenantAdminEmail))" -Headers $adminHeaders
Assert-True (($apiKeys.body | Measure-Object).Count -ge 1) "Owner should have at least one API key."
if ($fulfillment.body.message -match "Email delivery pending") {
    Write-Warn "Provisioning email ficou pendente; validar provider externamente."
} else {
    Write-Ok "Webhook provisionou tenant/plano/key com sucesso."
}

Write-Step "Criando dataset externo (fora do tenant) para validar isolamento RBAC"
$outsiderDataset = "smoke-out-$suffix"
$crawlOutside = Invoke-Api -Method "POST" -Path "/crawl" -Body @{
    terms = @($CrawlTerm)
    seeds = @($CrawlSeed)
    maxPages = 1
    maxDepth = 0
    useSitemaps = $false
    sameHostOnly = $true
    delayMs = 200
    outputPath = "dataset-$outsiderDataset.jsonl"
    datasetName = $outsiderDataset
    datasetOwner = $outsiderEmail
    datasetVisibility = "private"
    enforceQualityGate = $false
}
Assert-True ($crawlOutside.body.ok -eq $true) "Outsider crawl should succeed."
Write-Ok "Dataset outsider criado."

Write-Step "Fluxo 3: crawl incremental + snapshots de compliance"
$tenantDataset = "smoke-tenant-$suffix"
$crawlRequest = @{
    terms = @($CrawlTerm)
    seeds = @($CrawlSeed)
    maxPages = 1
    maxDepth = 0
    useSitemaps = $false
    sameHostOnly = $true
    delayMs = 200
    outputPath = "dataset-$tenantDataset.jsonl"
    datasetName = $tenantDataset
    datasetOwner = $TenantAdminEmail
    datasetVisibility = "private"
    enforceQualityGate = $false
    incrementalMode = $true
    incrementalContentHashSeedLimit = 10000
}
$crawl1 = Invoke-Api -Method "POST" -Path "/crawl" -Body $crawlRequest
Assert-True ($crawl1.body.ok -eq $true) "First incremental crawl should succeed."
$crawl2 = Invoke-Api -Method "POST" -Path "/crawl" -Body $crawlRequest
Assert-True ($crawl2.body.ok -eq $true) "Second incremental crawl should succeed."
Assert-True (-not [string]::IsNullOrWhiteSpace($crawl2.body.runId)) "Second crawl must return runId."

$snapshots = Invoke-Api -Method "GET" -Path "/compliance/runs/$($crawl2.body.runId)/snapshots?limit=50" -Headers $adminHeaders
Assert-True (($snapshots.body | Measure-Object).Count -ge 1) "Compliance snapshots must exist for run."

$firstChunks = [int]$crawl1.body.chunksWritten
$secondChunks = [int]$crawl2.body.chunksWritten
$secondDupe = 0
if ($crawl2.body.stats -and $crawl2.body.stats.skippedDupeContent) {
    $secondDupe = [int64]$crawl2.body.stats.skippedDupeContent
}
Assert-True (($secondChunks -le $firstChunks) -or ($secondDupe -gt 0)) "Incremental run should reduce writes or increase duplicate skip."
Write-Ok "Incremental validado (chunks1=$firstChunks, chunks2=$secondChunks, skippedDupe2=$secondDupe)."
Write-Ok "Snapshots de compliance coletados."

Write-Step "Fluxo 2: login portal + isolamento tenant_admin vs global_admin"
$tenantAdminLogin = Start-PortalSession -Email $TenantAdminEmail -ManualToken $TenantAdminToken
$globalAdminLogin = Start-PortalSession -Email $GlobalAdminEmail -ManualToken $GlobalAdminToken

$tenantRole = [string]$tenantAdminLogin.profile.role
$globalRole = [string]$globalAdminLogin.profile.role
Assert-True ($tenantRole -eq "tenant_admin") "Tenant admin role esperado 'tenant_admin', recebido '$tenantRole'."
Assert-True ($globalRole -eq "global_admin") "Global admin role esperado 'global_admin', recebido '$globalRole'."
Write-Ok "Roles corretos: tenant_admin e global_admin."

$tenantAdminSummary = Invoke-Api -Method "GET" -Path "/portal/admin/summary" -Session $tenantAdminLogin.session
$globalAdminSummary = Invoke-Api -Method "GET" -Path "/portal/admin/summary" -Session $globalAdminLogin.session
Assert-True ($tenantAdminSummary.body.datasets -le $globalAdminSummary.body.datasets) "Tenant admin should not see more datasets than global admin."

$tenantAdminDatasets = Invoke-Api -Method "GET" -Path "/portal/admin/datasets/status?limit=200" -Session $tenantAdminLogin.session
$globalAdminDatasets = Invoke-Api -Method "GET" -Path "/portal/admin/datasets/status?limit=200" -Session $globalAdminLogin.session
$tenantNames = @($tenantAdminDatasets.body | ForEach-Object { $_.datasetName })
$globalNames = @($globalAdminDatasets.body | ForEach-Object { $_.datasetName })
Assert-True ($globalNames -contains $outsiderDataset) "Global admin should see outsider dataset."
Assert-True (-not ($tenantNames -contains $outsiderDataset)) "Tenant admin must not see outsider dataset."
Write-Ok "Isolamento RBAC validado (tenant não vê dataset outsider)."

Write-Host ""
Write-Host "Smoke finalizado com sucesso." -ForegroundColor Green
Write-Host "eventId=$eventId"
Write-Host "tenantDataset=$tenantDataset run1=$($crawl1.body.runId) run2=$($crawl2.body.runId)"
Write-Host "outsiderDataset=$outsiderDataset run=$($crawlOutside.body.runId)"
