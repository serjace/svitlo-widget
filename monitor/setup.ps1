# Windows PowerShell 7. Values are passed to gh via stdin, never as process arguments.
param([Parameter(Mandatory)][ValidatePattern('^[0-9]{1,10}(,[0-9]{1,10}){0,4}$')][string]$Houses)
$ErrorActionPreference='Stop'
$repo='serjace/svitlo-widget'
$ghPath=(Get-Command gh.exe).Source
function Set-MonitorSecret([string]$Name,[string]$Value) {
    $start=[System.Diagnostics.ProcessStartInfo]::new()
    $start.FileName=$ghPath
    $start.Arguments="secret set $Name --repo $repo"
    $start.UseShellExecute=$false
    $start.CreateNoWindow=$true
    $start.RedirectStandardInput=$true
    $start.RedirectStandardError=$true
    $start.RedirectStandardOutput=$true
    $proc=[System.Diagnostics.Process]::Start($start)
    $proc.StandardInput.Write($Value)
    $proc.StandardInput.Close()
    if(!$proc.WaitForExit(30000) -or $proc.ExitCode -ne 0){throw 'secret'}
    $proc.Dispose()
}
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
[System.Windows.Forms.Application]::EnableVisualStyles()
$form=[Windows.Forms.Form]::new()
$form.Text='Світло • Telegram → GitHub Secrets'
$form.ClientSize=[Drawing.Size]::new(570,305)
$form.StartPosition='CenterScreen'
$form.Font=[Drawing.Font]::new('Segoe UI',10)
$form.FormBorderStyle='FixedDialog'
$form.MaximizeBox=$false
$form.Topmost=$true
function Add-Control($type,$x,$y,$w,$h,$text) {
    $item=New-Object "System.Windows.Forms.$type"
    $item.SetBounds($x,$y,$w,$h)
    $item.Text=$text
    $form.Controls.Add($item)
    return $item
}
$code='/start '+[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(5))
$null=Add-Control Label 16 12 530 30 '1. Надішліть своєму новому боту в особистий чат цю команду'
$challenge=Add-Control TextBox 16 45 340 30 $code
$challenge.ReadOnly=$true
$copy=Add-Control Button 370 42 170 34 'Скопіювати'
$copy.Add_Click({[Windows.Forms.Clipboard]::SetText($code)})
$null=Add-Control Label 16 89 534 26 '2. Вставте токен від @BotFather. Нікому його не пересилайте.'
$box=Add-Control TextBox 16 119 525 30 ''
$box.UseSystemPasswordChar=$true
$label=Add-Control Label 16 162 535 68 "Токен та ID чату підуть у секрети $repo. Файли з токеном не створюються."
$button=Add-Control Button 16 243 300 39 'Перевірити та зберегти'
$cancel=Add-Control Button 365 243 175 39 'Скасувати'
$cancel.Add_Click({$form.Close()})
$button.Add_Click({
    $button.Enabled=$false
    $cancel.Enabled=$false
    $label.Text='Перевіряю команду в Telegram…'
    $form.Refresh()
    try {
        $token=$box.Text.Trim()
        if($token -notmatch '^\d+:[A-Za-z0-9_-]+$'){throw 'invalid'}
        $result=Invoke-RestMethod -Method Post -Uri ("https://api.telegram.org/bot"+$token+"/getUpdates") -Body @{limit=100;timeout=0} -MaximumRedirection 0 -TimeoutSec 15
        $found=@($result.result | Where-Object {$_.message.chat.type -eq 'private' -and $_.message.text -ceq $code -and $_.message.chat.id -eq $_.message.from.id})
        if(!$found.Count){$label.Text='Команду не знайдено. Надішліть її боту з цього вікна і повторіть перевірку.';return}
        $id=[string]$found[-1].message.chat.id
        if($id -notmatch '^[1-9]\d+$'){throw 'invalid'}
        $label.Text='Зберігаю зашифровані секрети в GitHub…'
        $form.Refresh()
        Set-MonitorSecret MONITOR_HOUSE_IDS $Houses
        Set-MonitorSecret TELEGRAM_CHAT_ID $id
        Set-MonitorSecret TELEGRAM_BOT_TOKEN $token
        $box.Clear()
        $form.DialogResult=[Windows.Forms.DialogResult]::OK
        $form.Close()
    } catch {
        $label.Text=if($_.Exception.Message -eq 'secret'){'GitHub не прийняв секрет. Перевірте вхід gh та права доступу.'}else{'Перевірте токен, інтернет і чи не підключений бот до іншого сервісу.'}
    } finally {
        $token=$null
        $button.Enabled=$true
        $cancel.Enabled=$true
    }
})
$status=$form.ShowDialog()
$form.Dispose()
if($status -ne [Windows.Forms.DialogResult]::OK){exit 2}
Write-Output 'Secrets saved'
