#requires -Version 5.1
# End-to-end smoke test for the FactureStock stack (PowerShell version).
$ErrorActionPreference = 'Stop'

$RootDir = Split-Path -Parent $PSScriptRoot
Set-Location $RootDir

$envFile = Join-Path $RootDir '.env'
if (Test-Path $envFile) {
    Get-Content $envFile | ForEach-Object {
        if ($_ -match '^([A-Za-z_][A-Za-z0-9_]*)=(.*)$') {
            Set-Item -Path "env:$($Matches[1])" -Value $Matches[2]
        }
    }
}

$BaseUrl = if ($env:BASE_URL) { $env:BASE_URL } else { 'http://localhost:8080' }
$AdminUsername = if ($env:ADMIN_USERNAME) { $env:ADMIN_USERNAME } else { 'admin' }
if (-not $env:ADMIN_PASSWORD) { throw 'ADMIN_PASSWORD must be set (see .env)' }

function Invoke-Api {
    param(
        [string]$Method,
        [string]$Path,
        [string]$Body = '',
        [string]$Token = ''
    )
    $tmp = [System.IO.Path]::GetTempFileName()
    $bodyFile = $null
    $arguments = @('-s', '-o', $tmp, '-w', '%{http_code}', '-X', $Method, "$BaseUrl$Path")
    if ($Body) {
        $bodyFile = [System.IO.Path]::GetTempFileName()
        [System.IO.File]::WriteAllText($bodyFile, $Body, (New-Object System.Text.UTF8Encoding($false)))
        $arguments += @('-H', 'Content-Type: application/json', '--data-binary', "@$bodyFile")
    }
    if ($Token) { $arguments += @('-H', "Authorization: Bearer $Token") }
    $status = [int](& curl.exe @arguments)
    $content = if (Test-Path $tmp) { Get-Content $tmp -Raw } else { '' }
    Remove-Item $tmp -Force -ErrorAction SilentlyContinue
    if ($bodyFile) { Remove-Item $bodyFile -Force -ErrorAction SilentlyContinue }
    $json = $null
    if ($content) {
        try { $json = $content | ConvertFrom-Json } catch { $json = $null }
    }
    return [pscustomobject]@{ Status = $status; Body = $content; Json = $json }
}

function Assert-Status($Response, [int]$Expected, [string]$What) {
    if ($Response.Status -ne $Expected) {
        throw "$What : expected HTTP $Expected, got $($Response.Status) (body: $($Response.Body))"
    }
    Write-Host "OK: $What -> $Expected"
}

function Assert-Equals($Actual, $Expected, [string]$What) {
    if ([string]$Actual -ne [string]$Expected) {
        throw "$What : expected '$Expected', got '$Actual'"
    }
    Write-Host "OK: $What = $Expected"
}

function Invoke-Compose {
    param([Parameter(ValueFromRemainingArguments = $true)][string[]]$ComposeArgs)
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'SilentlyContinue'
    try {
        & docker compose @ComposeArgs 2>&1 | Out-Null
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previous
    }
    if ($exitCode -ne 0) { throw "docker compose $($ComposeArgs -join ' ') failed" }
}

function Wait-Health([string]$Url, [string]$Name, [int]$Attempts = 120) {
    for ($i = 0; $i -lt $Attempts; $i++) {
        try {
            $response = Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 5
            if ($response.StatusCode -eq 200) {
                Write-Host "OK: $Name is reachable"
                return
            }
        } catch {
            # not ready yet
        }
        Start-Sleep -Seconds 2
    }
    throw "$Name did not become reachable at $Url"
}

Write-Host '== 1. Waiting for the stack =='
Wait-Health "$BaseUrl/actuator/health" 'api-gateway'

Write-Host '== 2. Login =='
$loginBody = @{ username = $AdminUsername; password = $env:ADMIN_PASSWORD } | ConvertTo-Json -Compress
$login = Invoke-Api -Method POST -Path '/api/v1/auth/login' -Body $loginBody
Assert-Status $login 200 'login with ADMIN credentials'
$token = $login.Json.token
if (-not $token) { throw 'login did not return a JWT' }
Write-Host 'OK: JWT obtained'

Write-Host '== 3. Authentication and validation =='
$unauthorized = Invoke-Api -Method GET -Path '/api/v1/clients'
Assert-Status $unauthorized 401 'GET /clients without token'

$invalidClient = Invoke-Api -Method POST -Path '/api/v1/clients' -Body '{"name":""}' -Token $token
Assert-Status $invalidClient 400 'POST /clients with blank name'

Write-Host '== 4. Create client and product =='
$suffix = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
$clientBody = @{
    name = "Smoke Client $suffix"
    email = 'smoke@example.tn'
    taxId = '1234567A'
} | ConvertTo-Json -Compress
$client = Invoke-Api -Method POST -Path '/api/v1/clients' -Body $clientBody -Token $token
Assert-Status $client 201 'POST /clients with a valid tax id'
$clientId = $client.Json.id

$productBody = @{
    name = "Smoke Product $suffix"
    price = 10.000
    stock = 10
    taxCategory = 'STANDARD'
} | ConvertTo-Json -Compress
$product = $null
for ($i = 0; $i -lt 20; $i++) {
    $candidate = Invoke-Api -Method POST -Path '/api/v1/products' -Body $productBody -Token $token
    if ($candidate.Status -eq 201) { $product = $candidate; break }
    if ($candidate.Status -ne 503) { throw "POST /products failed with $($candidate.Status): $($candidate.Body)" }
    Start-Sleep -Seconds 3
}
if (-not $product) { throw "stock circuit did not recover (last status $($candidate.Status): $($candidate.Body))" }
Assert-Status $product 201 'POST /products (stock 10)'
$productId = $product.Json.id

Write-Host '== 5. Create an invoice (2 units) =='
$invoiceBody = @{
    clientId = $clientId
    lines = @(@{ productId = $productId; quantity = 2 })
} | ConvertTo-Json -Compress -Depth 5
$invoice = Invoke-Api -Method POST -Path '/api/v1/invoices' -Body $invoiceBody -Token $token
Assert-Status $invoice 201 'POST /invoices (2 units)'
Assert-Equals $invoice.Json.total '24.800' 'invoice total (10.000 x 2 x 1.19 + 1.000)'
if ($invoice.Json.number -notmatch '^INV-[0-9]{5}$') { throw "unexpected invoice number: $($invoice.Json.number)" }
Write-Host "OK: invoice number $($invoice.Json.number)"
$invoiceId = $invoice.Json.id

$productAfter = Invoke-Api -Method GET -Path "/api/v1/products/$productId" -Token $token
Assert-Status $productAfter 200 "GET /products/$productId"
Assert-Equals $productAfter.Json.stock '8' 'stock after reserving 2 units'

Write-Host '== 6. Business refusals =='
$tooLarge = @{
    clientId = $clientId
    lines = @(@{ productId = $productId; quantity = 20 })
} | ConvertTo-Json -Compress -Depth 5
$refused = Invoke-Api -Method POST -Path '/api/v1/invoices' -Body $tooLarge -Token $token
Assert-Status $refused 409 'POST /invoices above available stock'

$readInvoice = Invoke-Api -Method GET -Path "/api/v1/invoices/$invoiceId" -Token $token
Assert-Status $readInvoice 200 'GET created invoice'

Write-Host '== 7. Stock outage: 503 + circuit breaker OPEN =='
Invoke-Compose stop stock-service
$oneUnit = @{
    clientId = $clientId
    lines = @(@{ productId = $productId; quantity = 1 })
} | ConvertTo-Json -Compress -Depth 5
$outage = Invoke-Api -Method POST -Path '/api/v1/invoices' -Body $oneUnit -Token $token
Assert-Status $outage 503 'POST /invoices while stock-service is down'

$breakers = Invoke-Api -Method GET -Path '/actuator/circuitbreakers'
Assert-Status $breakers 200 'GET /actuator/circuitbreakers'
if ($breakers.Body -notmatch '"stock"') { throw "circuit breaker stock not reported: $($breakers.Body)" }
if ($breakers.Body -notmatch '"state":"OPEN"') { throw "circuit breaker stock is not OPEN: $($breakers.Body)" }
Write-Host 'OK: circuit breaker stock is OPEN'

Invoke-Compose start stock-service
Wait-Health 'http://localhost:8081/actuator/health' 'stock-service'

$recovered = $false
for ($i = 0; $i -lt 30; $i++) {
    $attempt = Invoke-Api -Method POST -Path '/api/v1/invoices' -Body $oneUnit -Token $token
    if ($attempt.Status -eq 201) { $recovered = $true; break }
    Start-Sleep -Seconds 3
}
if (-not $recovered) { throw "invoices did not recover after stock-service restart (last status $($attempt.Status): $($attempt.Body))" }
Write-Host 'OK: invoices recover after stock-service restart'

Write-Host '== 8. Tax outage: degraded invoice =='
$taxProductBody = @{
    name = "Smoke Tax Product $suffix"
    price = 10.000
    stock = 10
} | ConvertTo-Json -Compress
$taxProduct = Invoke-Api -Method POST -Path '/api/v1/products' -Body $taxProductBody -Token $token
Assert-Status $taxProduct 201 'POST /products for the tax outage test'
$taxProductId = $taxProduct.Json.id

Invoke-Compose stop tax-service
Start-Sleep -Seconds 2
$taxInvoiceBody = @{
    clientId = $clientId
    lines = @(@{ productId = $taxProductId; quantity = 1 })
} | ConvertTo-Json -Compress -Depth 5
$degraded = Invoke-Api -Method POST -Path '/api/v1/invoices' -Body $taxInvoiceBody -Token $token
Assert-Status $degraded 201 'POST /invoices while tax-service is down (degraded)'
Assert-Equals $degraded.Json.degraded 'True' 'degraded tax flag'
Assert-Equals $degraded.Json.total '12.900' 'degraded total (10.000 x 1 x 0.19 + 1.000)'

Invoke-Compose start tax-service
Wait-Health 'http://localhost:8082/actuator/health' 'tax-service'

$taxRecovered = $false
for ($i = 0; $i -lt 30; $i++) {
    $attempt = Invoke-Api -Method POST -Path '/api/v1/invoices' -Body $taxInvoiceBody -Token $token
    if ($attempt.Status -eq 201 -and $attempt.Json.degraded -eq $false) { $taxRecovered = $true; break }
    Start-Sleep -Seconds 3
}
if (-not $taxRecovered) { throw "tax computation did not recover after tax-service restart (last status $($attempt.Status): $($attempt.Body))" }
Write-Host 'OK: tax computation recovers after tax-service restart'

Write-Host ''
Write-Host 'SMOKE TEST PASSED'
