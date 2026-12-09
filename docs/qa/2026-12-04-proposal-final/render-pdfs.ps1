param([Parameter(Mandatory=$true)][string]$InputDirectory,[Parameter(Mandatory=$true)][string]$OutputDirectory)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null=[Windows.Storage.StorageFile,Windows.Storage,ContentType=WindowsRuntime]
$null=[Windows.Data.Pdf.PdfDocument,Windows.Data.Pdf,ContentType=WindowsRuntime]
$null=[Windows.Data.Pdf.PdfPageRenderOptions,Windows.Data.Pdf,ContentType=WindowsRuntime]
$null=[Windows.Storage.Streams.InMemoryRandomAccessStream,Windows.Storage.Streams,ContentType=WindowsRuntime]
$methods=[System.WindowsRuntimeSystemExtensions].GetMethods()
$asTaskOp=$methods|Where-Object {$_.Name -eq 'AsTask' -and $_.IsGenericMethodDefinition -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'}|Select-Object -First 1
$asTaskAction=$methods|Where-Object {$_.Name -eq 'AsTask' -and -not $_.IsGenericMethod -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncAction'}|Select-Object -First 1
if(-not $asTaskOp -or -not $asTaskAction){throw 'WinRT async projection missing'}
function Await-Result($Operation,[Type]$ResultType){$task=$asTaskOp.MakeGenericMethod($ResultType).Invoke($null,@($Operation));$task.GetAwaiter().GetResult()}
function Await-Action($Operation){$task=$asTaskAction.Invoke($null,@($Operation));$task.GetAwaiter().GetResult()}
if(Test-Path $OutputDirectory){throw 'Render folder already exists'}
New-Item -ItemType Directory -Path $OutputDirectory|Out-Null
Add-Type -AssemblyName System.Drawing
foreach($f in Get-ChildItem -LiteralPath $InputDirectory -Filter '*.pdf'){
 $storage=Await-Result ([Windows.Storage.StorageFile]::GetFileFromPathAsync($f.FullName)) ([Windows.Storage.StorageFile])
 $pdf=Await-Result ([Windows.Data.Pdf.PdfDocument]::LoadFromFileAsync($storage)) ([Windows.Data.Pdf.PdfDocument])
 if($pdf.PageCount -lt 1 -or $pdf.PageCount -gt 30){throw 'Unexpected page count'}
 Write-Output ($f.Name+' PAGES='+$pdf.PageCount)
 for($i=0;$i -lt $pdf.PageCount;$i++){
  $page=$pdf.GetPage([uint32]$i);$stream=[Windows.Storage.Streams.InMemoryRandomAccessStream]::new()
  try{
   $opt=[Windows.Data.Pdf.PdfPageRenderOptions]::new();$opt.DestinationWidth=1240
   Await-Action ($page.RenderToStreamAsync($stream,$opt))
   $stream.Seek(0)
   $net=[System.IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($stream)
   $path=Join-Path $OutputDirectory ($f.BaseName+'-'+($i+1).ToString('00')+'.png')
   $file=[IO.File]::Open($path,[IO.FileMode]::CreateNew)
   try{$net.CopyTo($file)}finally{$file.Dispose();$net.Dispose()}
   $img=[System.Drawing.Image]::FromFile($path)
   try{if($img.Width -lt 1000 -or $img.Height -lt 1200){throw 'Invalid rendered image'};Write-Output ($f.BaseName+'-'+($i+1)+' '+$img.Width+'x'+$img.Height+' '+(Get-FileHash $path).Hash)}
   finally{$img.Dispose()}
  }finally{$page.Dispose();$stream.Dispose()}
 }
}
