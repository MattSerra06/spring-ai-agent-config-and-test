# Windows PowerShell, current Windows user only. Never pass the key as an argument.
[CmdletBinding()]
param([ValidateSet('Start','Save','Forget','Simulation')][string]$Action='Start')
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Security
$scope=[Security.Cryptography.DataProtectionScope]::CurrentUser
$folder=Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'AgentStudio'
$path=Join-Path $folder 'openai.dpapi'

if ($Action -eq 'Forget') {
    if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path }
    Write-Output 'Clé locale effacée. Le serveur déjà lancé conserve sa session.'
    return
}

if ($Action -eq 'Save' -or ($Action -eq 'Start' -and !(Test-Path -LiteralPath $path))) {
    Add-Type -AssemblyName PresentationFramework
    [xml]$layout=@'
<Window xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation" Title="Agent Studio · Enregistrer la clé" Width="495" SizeToContent="Height" WindowStartupLocation="CenterScreen" ResizeMode="NoResize" Background="#F8FAFC" FontFamily="Segoe UI" Foreground="#14263E" Topmost="True">
 <StackPanel Margin="28,24">
  <TextBlock Text="Mémoriser la clé OpenAI" FontSize="23" FontWeight="SemiBold"/>
  <TextBlock Margin="0,10,0,18" TextWrapping="Wrap" FontSize="14" Text="Windows chiffre cette clé pour ton compte sur cet ordinateur. Agent Studio la réutilisera au prochain lancement avec studio.ps1."/>
  <PasswordBox Name="key" Height="40" Padding="9,6" FontSize="16" MaxLength="512" AutomationProperties.Name="Clé API OpenAI"/>
  <TextBlock Name="msg" Margin="0,10,0,20" TextWrapping="Wrap" FontSize="13" Foreground="#415674" Text="Aucun appel à OpenAI pendant l’enregistrement."/>
  <StackPanel Orientation="Horizontal" HorizontalAlignment="Right">
   <Button Name="cancel" IsCancel="True" Padding="15,8" Background="White" BorderBrush="#CBD5E1" Content="Annuler"/>
   <Button Name="ok" IsDefault="True" Margin="10,0,0,0" Padding="17,8" Background="#174DB6" BorderThickness="0" Foreground="White" FontWeight="SemiBold" Content="Enregistrer sur ce PC"/>
  </StackPanel>
 </StackPanel>
</Window>
'@
    $window=[Windows.Markup.XamlReader]::Load((New-Object System.Xml.XmlNodeReader $layout))
    $box=$window.FindName('key')
    $msg=$window.FindName('msg')
    $window.Add_ContentRendered({ $window.Activate() | Out-Null; $box.Focus() | Out-Null; $window.Topmost=$false })
    $window.FindName('ok').Add_Click({
        if ($box.IsEnabled -eq $false) { $window.DialogResult=$true; return }
        $box.Password=$box.Password.Trim()
        if ($box.Password -notmatch '^sk-\S{17,}$') {
            $msg.Text="Colle uniquement la clé OpenAI commençant par sk-… sans guillemets."
            return
        }
        $bytes=[Text.Encoding]::UTF8.GetBytes($box.Password)
        try {
            $null=[IO.Directory]::CreateDirectory($folder)
            $cipher=[Security.Cryptography.ProtectedData]::Protect($bytes,$null,$scope)
            [IO.File]::WriteAllBytes($path,$cipher)
            $box.IsEnabled=$false
            $window.FindName('cancel').Visibility='Collapsed'
            $window.FindName('ok').Content='Fermer'
            $msg.Foreground='#106748'
            $msg.Text='Clé chiffrée et enregistrée sur ce PC.'
        } catch {
            $msg.Text="Échec du stockage Windows (" + $_.Exception.GetType().Name + ")."
        } finally { [Array]::Clear($bytes,0,$bytes.Length); $box.Clear() }
    })
    $ok=$window.ShowDialog()
    $box.Clear()
    if ($box.IsEnabled -or $Action -eq 'Save') { return }
}

Push-Location (Join-Path $PSScriptRoot 'backend')
try {
    & mvn.cmd -B -ntp -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw 'Échec de compilation du serveur.' }
    $jar=Get-ChildItem -LiteralPath target -Filter 'agent-studio-*.jar' | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (!$jar) { throw 'Serveur introuvable.' }
    $info=New-Object Diagnostics.ProcessStartInfo
    $info.FileName=(Get-Command java.exe).Source
    $info.WorkingDirectory=$PWD.Path
    $info.Arguments='-jar "' + $jar.FullName + '"'
    $info.UseShellExecute=$false
    $info.EnvironmentVariables.Remove('STUDIO_OPENAI_API_KEY')
    try {
        if ($Action -eq 'Start') {
            $bytes=[Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($path),$null,$scope)
            try {
                $info.EnvironmentVariables['STUDIO_OPENAI_API_KEY']=[Text.Encoding]::UTF8.GetString($bytes)
            } finally { [Array]::Clear($bytes,0,$bytes.Length) }
        }
        $server=[Diagnostics.Process]::Start($info)
    } finally { $info.EnvironmentVariables.Remove('STUDIO_OPENAI_API_KEY') }
    $server.WaitForExit()
    if ($server.ExitCode -ne 0) { throw 'Serveur arrêté avec une erreur.' }
} finally { Pop-Location }
