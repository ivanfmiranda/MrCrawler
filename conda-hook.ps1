$Env:CONDA_EXE = "C:\Users\ivanf\miniconda3\Scripts\conda.exe"
$Env:_CE_M = $null
$Env:_CE_CONDA = $null
$Env:_CONDA_ROOT = "C:\Users\ivanf\miniconda3"
$Env:_CONDA_EXE = "C:\Users\ivanf\miniconda3\Scripts\conda.exe"
$CondaModuleArgs = @{ChangePs1 = $True}
Import-Module "$Env:_CONDA_ROOT\shell\condabin\Conda.psm1" -ArgumentList $CondaModuleArgs

conda activate base

Remove-Variable CondaModuleArgs
