"""Chay nhe may: chi dung khoang nua so nhan CPU, uu tien thap - may van dung binh thuong trong luc huan luyen."""
import os


def light():
    n = max(2, (os.cpu_count() or 4) // 2)
    os.environ.setdefault("OMP_NUM_THREADS", str(max(1, n - 1)))
    try:
        import psutil
        p = psutil.Process()
        p.cpu_affinity(list(range(n)))
        p.nice(psutil.BELOW_NORMAL_PRIORITY_CLASS if os.name == "nt" else 10)
    except Exception as e:
        print("khong gioi han duoc CPU:", e)
    return max(1, n - 1)
