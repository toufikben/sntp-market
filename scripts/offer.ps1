<#
.SYNOPSIS
    ينشر عرضاً (VIP) في تبويب «العروض» بأمر واحد.

.DESCRIPTION
    يرفع الصورة إلى bucket «shop-images» ثم ينشئ الحملة والعنصر في Supabase.
    الحملة تُنشأ غير مفعّلة افتراضياً؛ لا يظهر العرض في التطبيق قبل -Activate،
    وهو ما يجب أن يحدث بعد تأكيد الدفع فقط.

    لا يحتاج أي بناء ولا نشر: التطبيق يقرأ الجدول عند أول فتح أو زر «تحديث».

.PARAMETER Title
    عنوان العرض كما يظهر في البطاقة. إلزامي.

.PARAMETER Advertiser
    اسم المعلن — للإدارة فقط، لا يظهر للمستخدمين.

.PARAMETER Image
    مسار صورة محلية (jpg/png/webp). اختياري؛ بدونه تظهر البطاقة نصاً فقط.

.PARAMETER Description
    سطر أو سطران تحت العنوان.

.PARAMETER Phone
    رقم الهاتف المحلي كما يُطلب في زر الاتصال.

.PARAMETER WhatsApp
    رقم دولي بصيغة 213XXXXXXXXX بلا «+» ولا مسافات.

.PARAMETER Url
    رابط الموقع إن وجد (http/https فقط).

.PARAMETER Lat / Lng
    إحداثيات المحل لزر «الاتجاهات». يجب تمريرهما معاً.

.PARAMETER ShopId
    معرّف محل موجود لربط العرض به (اختياري).

.PARAMETER CampaignId
    أضف العنصر إلى حملة قائمة بدل إنشاء حملة جديدة (الحد 10 عناصر).

.PARAMETER Days
    مدة الباقة. الافتراضي 10، وهو سقف باقة ten_shops_10d.

.PARAMETER Nationwide
    باقة VIP وطنية: يظهر العرض في تبويب «العروض» لكل مستخدمي التطبيق، لا في سوق
    واحد فقط. يتطلب تشغيل supabase/admin/add-nationwide-ads.sql مرة واحدة.

.PARAMETER Activate
    فعّل الحملة فوراً. لا تستعمله قبل تأكيد الدفع.

.PARAMETER ActivateOnly
    لا ينشئ شيئاً: يفعّل حملة قائمة فقط (مع -CampaignId). هذه هي الخطوة التي
    تُنفَّذ بعد تأكيد الدفع.

.PARAMETER DeactivateOnly
    لا ينشئ شيئاً: يوقف حملة قائمة فقط (مع -CampaignId). الحملة المتوقفة تختفي
    من التطبيق عند أول تحديث، لكنها تبقى في القاعدة للمراجعة.

.PARAMETER List
    لا ينشئ شيئاً: يعرض آخر 20 حملة بأرقامها وحالتها ونافذة تواريخها. هذه أول
    خطوة في كل مرة — منها تأخذ رقم الحملة التي تريد تفعيلها أو إيقافها.

.EXAMPLE
    .\scripts\offer.ps1 -Title "تخفيض 20% على الأحذية" -Advertiser "مؤسسة النور" `
        -Image .\promo.jpg -Phone 0777776668 -WhatsApp 213777766681 `
        -Lat 36.75 -Lng 3.06 -Activate

.NOTES
    متغيرات البيئة المطلوبة:
      SNTP_SUPABASE_URL          مثال https://xxxx.supabase.co
      SNTP_SERVICE_ROLE_KEY      service_role — لا يُشارك ولا يُحفظ في git
#>
[CmdletBinding()]
param(
    [string]$Title,
    [string]$Advertiser,
    [string]$Image,
    [string]$Description,
    [string]$Phone,
    [string]$WhatsApp,
    [string]$Url,
    [double]$Lat = 0,
    [double]$Lng = 0,
    [string]$ShopId,
    [long]$CampaignId = 0,
    [int]$Days = 10,
    [string]$MarketSlug = 'sntp-el-hamiz',
    [switch]$Nationwide,
    [switch]$Activate,
    [switch]$ActivateOnly,
    [switch]$DeactivateOnly,
    [switch]$List
)

$ErrorActionPreference = 'Stop'

# ---------------------------------------------------------------- guard rails
$modes = @($List, $ActivateOnly, $DeactivateOnly) | Where-Object { $_ }
if ($modes.Count -gt 1) {
    throw "اختر وضعاً واحداً فقط: -List أو -ActivateOnly أو -DeactivateOnly."
}
if ($List) {
    if ($Title -or $Image -or $Advertiser) {
        throw "-List لا ينشئ عرضاً: احذف -Title و-Image و-Advertiser."
    }
    if ($CampaignId -ne 0 -or $Activate) { throw "-List لا يُستعمل مع -CampaignId ولا -Activate." }
}
if ($DeactivateOnly) {
    if ($CampaignId -eq 0) { throw "-DeactivateOnly يحتاج -CampaignId." }
    if ($Title -or $Image) { throw "-DeactivateOnly لا ينشئ عرضاً: احذف -Title و-Image." }
    if ($Activate) { throw "-DeactivateOnly لا يُستعمل مع -Activate." }
}
if ($ActivateOnly) {
    if ($CampaignId -eq 0) { throw "-ActivateOnly يحتاج -CampaignId." }
    if ($Title -or $Image) { throw "-ActivateOnly لا ينشئ عرضاً: احذف -Title و-Image." }
}

if (-not $ActivateOnly -and -not $DeactivateOnly -and -not $List) {
    if ([string]::IsNullOrWhiteSpace($Title)) { throw "-Title إلزامي." }
    if ([string]::IsNullOrWhiteSpace($Advertiser)) { throw "-Advertiser إلزامي." }
}
if ($Days -lt 1 -or $Days -gt 10) {
    throw "المدة يجب أن تكون بين 1 و10 أيام (باقة ten_shops_10d)."
}
if (($Lat -ne 0) -xor ($Lng -ne 0)) {
    throw "مرّر الإحداثيين معاً أو اتركهما صفراً."
}
if ($Url -and $Url -notmatch '^https?://') {
    throw "الرابط يجب أن يبدأ بـ http:// أو https://"
}
if ($WhatsApp -and $WhatsApp -notmatch '^\d{8,15}$') {
    throw "واتساب: أرقام فقط بصيغة دولية بلا + ولا مسافات، مثال 213777766681."
}

$base = $env:SNTP_SUPABASE_URL
$key  = $env:SNTP_SERVICE_ROLE_KEY
if ([string]::IsNullOrWhiteSpace($base) -or [string]::IsNullOrWhiteSpace($key)) {
    throw "عرّف SNTP_SUPABASE_URL و SNTP_SERVICE_ROLE_KEY في البيئة أولاً."
}
$base = $base.TrimEnd('/')

$headers = @{
    apikey        = $key
    Authorization = "Bearer $key"
}

function Invoke-Api {
    param(
        [string]$Method,
        [string]$Path,
        $Body,
        [string]$ContentType = 'application/json',
        [hashtable]$Extra = @{}
    )
    $h = @{} + $headers + $Extra
    $args = @{
        Uri         = "$base$Path"
        Method      = $Method
        Headers     = $h
        ContentType = $ContentType
    }
    if ($null -ne $Body) {
        if ($Body -is [byte[]]) {
            $args['Body'] = $Body
        } else {
            # Arabic must survive the trip: -Body <string> is re-encoded with the
            # console code page on Windows PowerShell and arrives as «????».
            $args['Body'] = [System.Text.Encoding]::UTF8.GetBytes(($Body | ConvertTo-Json -Depth 8 -Compress))
        }
    }
    Invoke-RestMethod @args
}

# ------------------------------------------------------------------ 1) upload
$imagePath = $null
if ($List) {
    $rows = Invoke-Api -Method Get -Path "/rest/v1/ad_campaigns?select=id,advertiser_name,active,nationwide,starts_at,ends_at,package&order=id.desc&limit=20"
    if ($null -eq $rows -or @($rows).Count -eq 0) {
        Write-Host "لا توجد حملات بعد." -ForegroundColor Yellow
        return
    }
    Write-Host ("{0,4}  {1,-28} {2,-8} {3,-6} {4}" -f 'id', 'المعلن', 'الحالة', 'وطنية', 'النافذة') -ForegroundColor DarkGray
    foreach ($r in @($rows)) {
        $state = if ($r.active) { 'مفعّلة' } else { 'متوقفة' }
        $nat   = if ($r.nationwide) { 'نعم' } else { 'لا' }
        $win   = '{0} → {1}' -f ([string]$r.starts_at).Substring(0, 10), ([string]$r.ends_at).Substring(0, 10)
        $color = if ($r.active) { 'Green' } else { 'DarkYellow' }
        Write-Host ("{0,4}  {1,-28} {2,-8} {3,-6} {4}" -f $r.id, $r.advertiser_name, $state, $nat, $win) -ForegroundColor $color
    }
    Write-Host ""
    Write-Host "للتفعيل بعد الدفع: .\scripts\offer.ps1 -CampaignId <id> -ActivateOnly" -ForegroundColor DarkGray
    Write-Host "للإيقاف:           .\scripts\offer.ps1 -CampaignId <id> -DeactivateOnly" -ForegroundColor DarkGray
    return
}

if ($DeactivateOnly) {
    Invoke-Api -Method Patch -Path "/rest/v1/ad_campaigns?id=eq.$CampaignId" `
        -Body @{ active = $false } -Extra @{ Prefer = 'return=minimal' } | Out-Null
    Write-Host "الحملة $CampaignId موقوفة الآن — لن تظهر في التطبيق بعد التحديث التالي." -ForegroundColor Yellow
    return
}

if ($ActivateOnly) {
    Invoke-Api -Method Patch -Path "/rest/v1/ad_campaigns?id=eq.$CampaignId" `
        -Body @{ active = $true } -Extra @{ Prefer = 'return=minimal' } | Out-Null
    Write-Host "الحملة $CampaignId مفعّلة الآن — ستظهر في التطبيق عند أول تحديث." -ForegroundColor Yellow
    return
}

if ($Image) {
    if (-not (Test-Path -LiteralPath $Image)) { throw "الصورة غير موجودة: $Image" }
    $ext = [System.IO.Path]::GetExtension($Image).ToLowerInvariant()
    $types = @{ '.jpg' = 'image/jpeg'; '.jpeg' = 'image/jpeg'; '.png' = 'image/png'; '.webp' = 'image/webp' }
    if (-not $types.ContainsKey($ext)) { throw "صيغة غير مدعومة: $ext (استعمل jpg أو png أو webp)." }

    $name = '{0}-{1}{2}' -f (Get-Date -Format 'yyyyMMdd-HHmmss'), ([guid]::NewGuid().ToString('N').Substring(0, 6)), $ext
    $key = "offers/$name"
    $bytes = [System.IO.File]::ReadAllBytes((Resolve-Path -LiteralPath $Image))

    Invoke-Api -Method Post -Path "/storage/v1/object/shop-images/$key" -Body $bytes `
        -ContentType $types[$ext] -Extra @{ 'x-upsert' = 'false' } | Out-Null
    $imagePath = $key
    Write-Host "الصورة: $key" -ForegroundColor DarkGray
}

# ---------------------------------------------------------------- 2) campaign
$targetCampaign = $CampaignId
if ($targetCampaign -eq 0) {
    $now = (Get-Date).ToUniversalTime()
    $campaign = Invoke-Api -Method Post -Path '/rest/v1/ad_campaigns' -Body @{
        market_slug     = $MarketSlug
        advertiser_name = $Advertiser
        package         = 'ten_shops_10d'
        starts_at       = $now.ToString('yyyy-MM-ddTHH:mm:ssZ')
        ends_at         = $now.AddDays($Days).ToString('yyyy-MM-ddTHH:mm:ssZ')
        active          = $false
        nationwide      = [bool]$Nationwide
    } -Extra @{ Prefer = 'return=representation' }
    $targetCampaign = [long]($campaign | Select-Object -First 1).id
    Write-Host "الحملة: $targetCampaign (غير مفعّلة)" -ForegroundColor DarkGray
}

# ------------------------------------------------------------------- 3) item
$item = @{
    campaign_id = $targetCampaign
    title       = $Title
    sort_order  = 0
}
if ($Description) { $item.description = $Description }
if ($imagePath)   { $item.image_path  = $imagePath }
if ($Phone)       { $item.phone       = $Phone }
if ($WhatsApp)    { $item.whatsapp    = $WhatsApp }
if ($Url)         { $item.url         = $Url }
if ($ShopId)      { $item.shop_id     = $ShopId }
if ($Lat -ne 0)   { $item.lat = $Lat; $item.lng = $Lng }

Invoke-Api -Method Post -Path '/rest/v1/ad_items' -Body $item -Extra @{ Prefer = 'return=minimal' } | Out-Null
Write-Host "تمت إضافة العرض إلى الحملة $targetCampaign." -ForegroundColor Green

# ---------------------------------------------------------------- 4) activate
if ($Activate) {
    Invoke-Api -Method Patch -Path "/rest/v1/ad_campaigns?id=eq.$targetCampaign" `
        -Body @{ active = $true } -Extra @{ Prefer = 'return=minimal' } | Out-Null
    Write-Host "الحملة مفعّلة الآن — ستظهر في التطبيق عند أول تحديث." -ForegroundColor Yellow
} else {
    Write-Host "لم تُفعّل. بعد تأكيد الدفع:" -ForegroundColor Yellow
    Write-Host "  update public.ad_campaigns set active = true where id = $targetCampaign;" -ForegroundColor DarkGray
    Write-Host "أو: .\scripts\offer.ps1 -CampaignId $targetCampaign -ActivateOnly" -ForegroundColor DarkGray
}
