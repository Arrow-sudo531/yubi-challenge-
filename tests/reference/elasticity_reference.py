"""Reference values for ElasticityTest, computed independently with SciPy / NumPy.

Run:  pip install scipy==1.15.3 numpy mpmath==1.3.0 && python tests/reference/elasticity_reference.py

Student t quantiles: the exact reference is mpmath at 50 significant digits. SciPy's stats.t.ppf is
printed for comparison only; it was found to be off by up to ~4e-11 relative (see AI_LOG.md #5).
Output is recorded in tests/reference/elasticity_reference.txt.

The dataset is SYNTHETIC (hand-written for testing), not market data.
"""
import mpmath as mp
import numpy as np
import scipy
from scipy import stats

print(f"SciPy {scipy.__version__}, NumPy {np.__version__}")

# Student t 97.5% quantiles: exact (mpmath) and SciPy's error against it.
mp.mp.dps = 50
print(f"mpmath {mp.__version__}")


def t_ppf_exact(p, df):
    nu = mp.mpf(df)
    f = lambda t: mp.betainc(nu / 2, mp.mpf(1) / 2, 0, nu / (nu + t * t), regularized=True) / 2 - (1 - p)
    return mp.findroot(f, mp.mpf(2))


for df in [1, 2, 3, 5, 10, 30, 100, 1000, 10**4, 10**5, 10**6, 10**9]:
    exact = t_ppf_exact(mp.mpf("0.975"), df)
    sp = stats.t.ppf(0.975, df)
    print(f"t975 df={df} exact={mp.nstr(exact, 20)} scipy_rel_err={float((sp - exact) / exact):+.2e}")
for a in [100, 1000, 5 * 10**5, 5 * 10**8]:
    a = mp.mpf(a)
    print(f"lnGamma(a+1/2)-lnGamma(a) a={mp.nstr(a, 10)} {mp.nstr(mp.loggamma(a + mp.mpf(1) / 2) - mp.loggamma(a), 25)}")
# CDF spot checks.
for t, df in [(1.0, 1), (2.5, 4), (-1.3, 7), (0.2, 50)]:
    print(f"cdf t={t} df={df} {stats.t.cdf(t, df):.15f}")

# SYNTHETIC price/quantity data.
price = np.array([98.2, 98.9, 99.4, 99.8, 100.1, 100.5, 100.9, 101.3, 101.8, 102.2, 102.9, 103.5])
qty = np.array([1520, 1410, 1385, 1302, 1290, 1215, 1188, 1120, 1075, 1050, 980, 940], dtype=float)
res = stats.linregress(np.log(price), np.log(qty))
n = len(price)
tc = stats.t.ppf(0.975, n - 2)
print(f"slope {res.slope:.15f}")
print(f"stderr {res.stderr:.15f}")
print(f"intercept {res.intercept:.15f}")
print(f"r2 {res.rvalue ** 2:.15f}")
print(f"ci {res.slope - tc * res.stderr:.15f} {res.slope + tc * res.stderr:.15f}")
